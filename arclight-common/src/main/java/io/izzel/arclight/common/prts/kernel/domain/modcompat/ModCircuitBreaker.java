/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Domain-wide circuit breaker enforcing strictly downward tier demotion (L2 -> L1.5 -> L1 -> L0)
 * on runtime exceptions or repeated cross-island write conflicts without ever replaying a partial
 * tick. Hard main-thread mods (for example persistence coordinators) remain pinned at L0. */
public final class ModCircuitBreaker {

    private static final Logger LOGGER = LoggerFactory.getLogger(ModCircuitBreaker.class);

    /** Key scoping a circuit-breaker record to one mod/topology group and one domain. */
    public record CircuitKey(String groupId, ModDomain.Kind domain) {
    }

    /** Immutable snapshot of circuit-breaker telemetry and active demotions. */
    public record Snapshot(long totalDemotions, long totalExceptions, long totalCrossIslandConflicts,
                           long totalDynamicClaims, Map<String, ModDomain.Tier> activeOverrides) {
    }

    private static final class Entry {
        volatile ModDomain.Tier tier;
        final AtomicInteger consecutiveConflicts = new AtomicInteger();
        final AtomicLong lastConflictTick = new AtomicLong(Long.MIN_VALUE);

        Entry(ModDomain.Tier initial) {
            this.tier = initial;
        }
    }

    private static final int CONFLICT_DEMOTION_THRESHOLD = 3;
    private static final int DOMAIN_COUNT = ModDomain.Kind.values().length;
    private static final Set<String> HARD_L0_MODS = ConcurrentHashMap.newKeySet();

    static {
        Collections.addAll(HARD_L0_MODS, "rtsbuilding");
    }

    private static final ConcurrentHashMap<String, Entry[]> ENTRIES = new ConcurrentHashMap<>();
    private static final AtomicLong VERSION = new AtomicLong(1L);
    private static final AtomicLong TOTAL_DEMOTIONS = new AtomicLong();
    private static final AtomicLong TOTAL_EXCEPTIONS = new AtomicLong();
    private static final AtomicLong TOTAL_CONFLICTS = new AtomicLong();
    private static final AtomicLong TOTAL_DYNAMIC_CLAIMS = new AtomicLong();

    private ModCircuitBreaker() {
    }

    /** Monotonic version bumped whenever any hard L0 pin or circuit demotion changes. */
    public static long version() {
        return VERSION.get();
    }

    /** Pins a mod id permanently to L0 main-thread execution across all domains. */
    public static void pinToMainThread(String modId) {
        if (modId != null && !modId.isBlank()) {
            if (HARD_L0_MODS.add(modId.trim().toLowerCase(Locale.ROOT))) {
                VERSION.incrementAndGet();
            }
        }
    }

    /** Whether {@code modId} is hard-pinned to L0 main-thread serial execution. */
    public static boolean isHardPinnedL0(String modId) {
        if (modId == null || modId.isEmpty() || HARD_L0_MODS.isEmpty() || modId.startsWith("cls:")) {
            return false;
        }
        if (HARD_L0_MODS.contains(modId)) {
            return true;
        }
        for (int i = 0, n = modId.length(); i < n; i++) {
            char c = modId.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                return HARD_L0_MODS.contains(modId.toLowerCase(Locale.ROOT));
            }
        }
        return false;
    }

    /** Resolves the effective tier for {@code (groupId, domain)} capped by any active demotion. */
    public static ModDomain.Tier effectiveTier(String groupId, ModDomain.Kind domain,
                                               ModDomain.Tier candidate) {
        if (groupId == null || groupId.isEmpty() || domain == null || candidate == null) {
            return ModDomain.Tier.L0_MAIN;
        }
        if (isHardPinnedL0(groupId)) {
            return ModDomain.Tier.L0_MAIN;
        }
        if (ENTRIES.isEmpty()) {
            return candidate;
        }
        Entry[] perDomain = ENTRIES.get(groupId);
        if (perDomain == null) {
            return candidate;
        }
        Entry entry = perDomain[domain.ordinal()];
        if (entry == null) {
            return candidate;
        }
        ModDomain.Tier capped = entry.tier;
        return capped.ordinal() < candidate.ordinal() ? capped : candidate;
    }

    private static Entry getOrCreateEntry(String groupId, ModDomain.Kind domain, ModDomain.Tier initial) {
        Entry[] perDomain = ENTRIES.computeIfAbsent(groupId, ignored -> new Entry[DOMAIN_COUNT]);
        int idx = domain.ordinal();
        Entry existing = perDomain[idx];
        if (existing != null) {
            return existing;
        }
        synchronized (perDomain) {
            if (perDomain[idx] == null) {
                perDomain[idx] = new Entry(initial);
            }
            return perDomain[idx];
        }
    }

    /** Records an unhandled worker failure and demotes the group strictly one tier downward. */
    public static ModDomain.Tier recordFailure(String groupId, ModDomain.Kind domain,
                                               ModDomain.Tier currentTier, Throwable cause) {
        if (ModWaveScope.unwrapCrossIslandWrite(cause) != null) {
            return recordCrossIslandConflict(groupId, domain, currentTier, 0L);
        }
        TOTAL_EXCEPTIONS.incrementAndGet();
        if (groupId == null || groupId.isEmpty() || domain == null) {
            return ModDomain.Tier.L0_MAIN;
        }
        ModDomain.Tier base = currentTier == null ? ModDomain.Tier.L1_LANE : currentTier;
        Entry entry = getOrCreateEntry(groupId, domain, base);
        ModDomain.Tier next;
        synchronized (entry) {
            ModDomain.Tier effective = entry.tier.ordinal() < base.ordinal() ? entry.tier : base;
            next = effective.demote();
            if (next != entry.tier) {
                entry.tier = next;
                TOTAL_DEMOTIONS.incrementAndGet();
                VERSION.incrementAndGet();
            }
            entry.consecutiveConflicts.set(0);
        }
        LOGGER.warn("[PRTS-modcompat] demoted {}:{} from {} to {} after worker fault: {}",
            groupId, domain, base, next, formatFault(cause));
        return next;
    }

    private static String formatFault(Throwable cause) {
        if (cause == null) {
            return "unknown";
        }
        Throwable root = cause;
        int depth = 0;
        while (depth++ < 8) {
            Throwable next = root.getCause();
            if (next == null && root instanceof net.minecraft.ReportedException re && re.getReport() != null) {
                next = re.getReport().getException();
            }
            if (next == null || next == root) {
                break;
            }
            root = next;
        }
        StringBuilder sb = new StringBuilder(160);
        sb.append(root);
        StackTraceElement[] frames = root.getStackTrace();
        for (int i = 0; i < Math.min(4, frames.length); i++) {
            sb.append(" <- ").append(frames[i]);
        }
        return sb.toString();
    }

    /** Records a true cross-island write conflict; first occurrences expand the footprint for
     * next-tick union-find merging, and repeated conflicts demote one tier downward. */
    public static ModDomain.Tier recordCrossIslandConflict(String groupId, ModDomain.Kind domain,
                                                           ModDomain.Tier currentTier, long gameTime) {
        TOTAL_CONFLICTS.incrementAndGet();
        if (groupId == null || groupId.isEmpty() || domain == null) {
            return ModDomain.Tier.L0_MAIN;
        }
        ModDomain.Tier base = currentTier == null ? ModDomain.Tier.L1_5_TOPOLOGY : currentTier;
        Entry entry = getOrCreateEntry(groupId, domain, base);
        synchronized (entry) {
            long prev = entry.lastConflictTick.getAndSet(gameTime);
            int streak = (prev != Long.MIN_VALUE && gameTime - prev <= 20L)
                ? entry.consecutiveConflicts.incrementAndGet()
                : entry.consecutiveConflicts.updateAndGet(ignored -> 1);
            if (streak >= CONFLICT_DEMOTION_THRESHOLD) {
                ModDomain.Tier effective = entry.tier.ordinal() < base.ordinal() ? entry.tier : base;
                ModDomain.Tier next = effective.demote();
                if (next != entry.tier) {
                    entry.tier = next;
                    TOTAL_DEMOTIONS.incrementAndGet();
                    VERSION.incrementAndGet();
                }
                entry.consecutiveConflicts.set(0);
                LOGGER.warn("[PRTS-modcompat] demoted {}:{} to {} after {} cross-island conflicts",
                    groupId, domain, next, streak);
                return next;
            }
            return entry.tier;
        }
    }

    /** Records one lock-free dynamic claim of an unowned chunk during a mod wave. */
    public static void noteDynamicClaim() {
        TOTAL_DYNAMIC_CLAIMS.incrementAndGet();
    }

    /** Captures a consistent read-only snapshot of circuit-breaker counters and tier overrides. */
    public static Snapshot snapshot() {
        Map<String, ModDomain.Tier> overrides = new HashMap<>(ENTRIES.size() * 2);
        ModDomain.Kind[] kinds = ModDomain.Kind.values();
        for (Map.Entry<String, Entry[]> e : ENTRIES.entrySet()) {
            Entry[] arr = e.getValue();
            for (int i = 0; i < arr.length; i++) {
                Entry entry = arr[i];
                if (entry != null) {
                    overrides.put(e.getKey() + ":" + kinds[i], entry.tier);
                }
            }
        }
        return new Snapshot(
            TOTAL_DEMOTIONS.get(),
            TOTAL_EXCEPTIONS.get(),
            TOTAL_CONFLICTS.get(),
            TOTAL_DYNAMIC_CLAIMS.get(),
            Map.copyOf(overrides));
    }

    /** Clears all dynamic circuit-breaker state (intended for tests and clean reloads). */
    public static void resetForTests() {
        ENTRIES.clear();
        TOTAL_DEMOTIONS.set(0);
        TOTAL_EXCEPTIONS.set(0);
        TOTAL_CONFLICTS.set(0);
        TOTAL_DYNAMIC_CLAIMS.set(0);
        VERSION.incrementAndGet();
    }
}
