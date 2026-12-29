/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Domain-wide circuit breaker separating cross-island footprint expansion from severe concurrency
 * faults. Cross-island write conflicts escalate through halo boost, local topology fallback, and
 * bounded cooldown-probed L1_LANE isolation without ever dropping to L0_MAIN. */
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
        volatile int haloBoost;
        volatile boolean useFallbackTopology;
        long conflictWindowStart = Long.MIN_VALUE;
        int conflictWindowCount;
        int sustainedConflictWindows;
        long conflictDemotedAtTick = Long.MIN_VALUE;
        int conflictProbeCount;
        long faultWindowStart = Long.MIN_VALUE;
        int faultWindowCount;

        Entry(ModDomain.Tier initial) {
            this.tier = initial;
        }
    }

    static final long CONFLICT_WINDOW_TICKS = 40L;
    static final int L1_HALO_BOOST_THRESHOLD = 8;
    static final int L2_FALLBACK_CONFLICTS_PER_WINDOW = 8;
    static final int L2_FALLBACK_SUSTAINED_WINDOWS = 2;
    static final int L3_LANE_CONFLICTS_PER_WINDOW = 12;
    static final int L3_LANE_SUSTAINED_WINDOWS = 3;
    static final long CONFLICT_PROBE_COOLDOWN_TICKS = 1200L;
    static final int MAX_CONFLICT_PROBES = 2;
    static final long FAULT_WINDOW_TICKS = 100L;
    static final int NON_SEVERE_FAULT_THRESHOLD = 3;

    private static final int DOMAIN_COUNT = ModDomain.Kind.values().length;
    private static final Set<String> HARD_L0_MODS = ConcurrentHashMap.newKeySet();

    static {
        Collections.addAll(HARD_L0_MODS, "rtsbuilding");
    }

    private static final ConcurrentHashMap<String, AtomicReferenceArray<Entry>> ENTRIES = new ConcurrentHashMap<>();
    private static final AtomicLong VERSION = new AtomicLong(1L);
    private static final AtomicLong SERVER_TICK_CLOCK = new AtomicLong(0L);
    private static final AtomicLong LAST_OBSERVED_TICK = new AtomicLong(0L);
    private static final AtomicBoolean HAS_PENDING_PROBES = new AtomicBoolean(false);
    private static final AtomicLong TOTAL_DEMOTIONS = new AtomicLong();
    private static final AtomicLong TOTAL_EXCEPTIONS = new AtomicLong();
    private static final AtomicLong TOTAL_CONFLICTS = new AtomicLong();
    private static final AtomicLong TOTAL_DYNAMIC_CLAIMS = new AtomicLong();

    private ModCircuitBreaker() {
    }

    /** Monotonic version bumped whenever any hard L0 pin, halo boost, fallback, or demotion changes. */
    public static long version() {
        return VERSION.get();
    }

    /** Per-tick host hook driving bounded cooldown probe recovery for conflict-demoted L1_LANE groups. */
    public static void onServerTick(long tickSeq) {
        if (tickSeq > 0L) {
            SERVER_TICK_CLOCK.lazySet(tickSeq);
            LAST_OBSERVED_TICK.lazySet(tickSeq);
        }
        if (!HAS_PENDING_PROBES.compareAndSet(true, false)) {
            return;
        }
        boolean anyPending = false;
        boolean recoveredAny = false;
        ModDomain.Kind[] kinds = ModDomain.Kind.values();
        for (Map.Entry<String, AtomicReferenceArray<Entry>> mapEntry : ENTRIES.entrySet()) {
            String groupId = mapEntry.getKey();
            AtomicReferenceArray<Entry> perDomain = mapEntry.getValue();
            for (int d = 0; d < perDomain.length(); d++) {
                Entry entry = perDomain.get(d);
                if (entry == null) {
                    continue;
                }
                synchronized (entry) {
                    if (entry.conflictDemotedAtTick == Long.MIN_VALUE) {
                        continue;
                    }
                    if (entry.tier != ModDomain.Tier.L1_LANE || entry.conflictProbeCount >= MAX_CONFLICT_PROBES) {
                        entry.conflictDemotedAtTick = Long.MIN_VALUE;
                        continue;
                    }
                    if (tickSeq < entry.conflictDemotedAtTick) {
                        entry.conflictDemotedAtTick = tickSeq;
                        anyPending = true;
                    } else if (tickSeq - entry.conflictDemotedAtTick >= CONFLICT_PROBE_COOLDOWN_TICKS) {
                        entry.tier = ModDomain.Tier.L1_5_TOPOLOGY;
                        entry.haloBoost = 1;
                        entry.useFallbackTopology = true;
                        entry.conflictProbeCount++;
                        entry.conflictDemotedAtTick = Long.MIN_VALUE;
                        entry.conflictWindowStart = Long.MIN_VALUE;
                        entry.conflictWindowCount = 0;
                        entry.sustainedConflictWindows = 0;
                        recoveredAny = true;
                        LOGGER.info("[PRTS-modcompat] probe-recovered {}:{} to L1_5_TOPOLOGY (probe {}/{})",
                            groupId, kinds[d], entry.conflictProbeCount, MAX_CONFLICT_PROBES);
                    } else {
                        anyPending = true;
                    }
                }
            }
        }
        // A worker can enqueue a new probe while the host scans another entry.
        if (anyPending) {
            HAS_PENDING_PROBES.set(true);
        }
        if (recoveredAny) {
            VERSION.incrementAndGet();
        }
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

    /** Returns the active halo radius boost (0 or 1) learned for {@code (groupId, domain)}. */
    public static int haloBoost(String groupId, ModDomain.Kind domain) {
        Entry entry = lookupEntry(groupId, domain);
        return entry != null ? entry.haloBoost : 0;
    }

    /** Returns true when repeated cross-island conflicts activated local fallback topology for this group. */
    public static boolean useFallbackTopology(String groupId, ModDomain.Kind domain) {
        Entry entry = lookupEntry(groupId, domain);
        return entry != null && entry.useFallbackTopology;
    }

    private static Entry lookupEntry(String groupId, ModDomain.Kind domain) {
        if (groupId == null || groupId.isEmpty() || domain == null || ENTRIES.isEmpty()) {
            return null;
        }
        AtomicReferenceArray<Entry> perDomain = ENTRIES.get(groupId);
        return perDomain != null ? perDomain.get(domain.ordinal()) : null;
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
        Entry entry = lookupEntry(groupId, domain);
        if (entry == null) {
            return candidate;
        }
        ModDomain.Tier capped = entry.tier;
        return capped.ordinal() < candidate.ordinal() ? capped : candidate;
    }

    private static Entry getOrCreateEntry(String groupId, ModDomain.Kind domain, ModDomain.Tier initial) {
        AtomicReferenceArray<Entry> perDomain = ENTRIES.computeIfAbsent(groupId,
            ignored -> new AtomicReferenceArray<>(DOMAIN_COUNT));
        int idx = domain.ordinal();
        Entry existing = perDomain.get(idx);
        if (existing != null) {
            return existing;
        }
        Entry candidate = new Entry(initial);
        Entry winner = perDomain.compareAndExchange(idx, null, candidate);
        return winner == null ? candidate : winner;
    }

    /** Returns true for structural concurrency faults requiring immediate single-strike demotion. */
    public static boolean isSevereConcurrentFault(Throwable cause) {
        Throwable cur = cause;
        int depth = 0;
        while (cur != null && depth++ < 8) {
            if (cur instanceof ConcurrentModificationException
                    || cur instanceof ArrayIndexOutOfBoundsException
                    || cur instanceof IndexOutOfBoundsException
                    || cur instanceof NullPointerException
                    || cur instanceof IllegalStateException
                    || cur instanceof AssertionError
                    || cur instanceof LinkageError) {
                return true;
            }
            Throwable next = cur.getCause();
            if (next == null && cur instanceof net.minecraft.ReportedException re && re.getReport() != null) {
                next = re.getReport().getException();
            }
            if (next == cur) {
                break;
            }
            cur = next;
        }
        return false;
    }

    private static long resolveTick(long candidateTick) {
        long serverTick = SERVER_TICK_CLOCK.get();
        if (serverTick > 0L) {
            return serverTick;
        }
        if (candidateTick > 0L) {
            LAST_OBSERVED_TICK.lazySet(candidateTick);
            return candidateTick;
        }
        ModWaveScope scope = ModWaveScope.current();
        if (scope != null && scope.gameTime() > 0L) {
            return scope.gameTime();
        }
        long last = LAST_OBSERVED_TICK.get();
        return last > 0L ? last : 1L;
    }

    /** Records an unhandled worker failure; severe concurrency faults demote immediately while
     * non-severe logic exceptions require 3 occurrences within 100 ticks. */
    public static ModDomain.Tier recordFailure(String groupId, ModDomain.Kind domain,
                                               ModDomain.Tier currentTier, Throwable cause) {
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                .unwrapColdChunkPending(cause) != null) {
            return currentTier == null ? ModDomain.Tier.L1_5_TOPOLOGY : currentTier;
        }
        if (ModWaveScope.unwrapCrossIslandWrite(cause) != null) {
            return recordCrossIslandConflict(groupId, domain, currentTier, resolveTick(0L));
        }
        TOTAL_EXCEPTIONS.incrementAndGet();
        if (groupId == null || groupId.isEmpty() || domain == null) {
            return ModDomain.Tier.L0_MAIN;
        }
        ModDomain.Tier base = currentTier == null ? ModDomain.Tier.L1_LANE : currentTier;
        Entry entry = getOrCreateEntry(groupId, domain, base);
        boolean severe = isSevereConcurrentFault(cause);
        long nowTick = resolveTick(0L);
        ModDomain.Tier next;
        boolean demoted = false;
        synchronized (entry) {
            if (!severe) {
                if (entry.faultWindowStart == Long.MIN_VALUE
                        || nowTick < entry.faultWindowStart
                        || nowTick - entry.faultWindowStart > FAULT_WINDOW_TICKS) {
                    entry.faultWindowStart = nowTick;
                    entry.faultWindowCount = 1;
                } else {
                    entry.faultWindowCount++;
                }
                if (entry.faultWindowCount < NON_SEVERE_FAULT_THRESHOLD) {
                    return entry.tier.ordinal() < base.ordinal() ? entry.tier : base;
                }
                entry.faultWindowStart = Long.MIN_VALUE;
                entry.faultWindowCount = 0;
            }
            ModDomain.Tier effective = entry.tier.ordinal() < base.ordinal() ? entry.tier : base;
            next = effective.demote();
            if (next != entry.tier) {
                entry.tier = next;
                entry.conflictDemotedAtTick = Long.MIN_VALUE;
                TOTAL_DEMOTIONS.incrementAndGet();
                VERSION.incrementAndGet();
                demoted = true;
            }
            entry.conflictWindowCount = 0;
            entry.sustainedConflictWindows = 0;
        }
        if (demoted) {
            LOGGER.warn("[PRTS-modcompat] demoted {}:{} from {} to {} after worker fault: {}",
                groupId, domain, base, next, formatFault(cause));
        }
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

    /** Records a cross-island write conflict with 3-stage escalation: L1 halo boost (+1),
     * L2 local topology fallback, and L3 sustained 3-window L1_LANE demotion (never L0_MAIN)
     * with bounded 1200-tick cooldown probe recovery. */
    public static ModDomain.Tier recordCrossIslandConflict(String groupId, ModDomain.Kind domain,
                                                           ModDomain.Tier currentTier, long gameTime) {
        TOTAL_CONFLICTS.incrementAndGet();
        if (groupId == null || groupId.isEmpty() || domain == null) {
            return ModDomain.Tier.L0_MAIN;
        }
        ModDomain.Tier base = currentTier == null ? ModDomain.Tier.L1_5_TOPOLOGY : currentTier;
        if (base == ModDomain.Tier.L0_MAIN) {
            return ModDomain.Tier.L0_MAIN;
        }
        long tick = resolveTick(gameTime);
        Entry entry = getOrCreateEntry(groupId, domain, base);
        synchronized (entry) {
            if (entry.tier == ModDomain.Tier.L1_LANE || entry.tier == ModDomain.Tier.L0_MAIN) {
                return entry.tier;
            }
            boolean newWindow = entry.conflictWindowStart == Long.MIN_VALUE
                || tick < entry.conflictWindowStart
                || tick - entry.conflictWindowStart >= CONFLICT_WINDOW_TICKS;
            if (newWindow) {
                if (entry.conflictWindowStart != Long.MIN_VALUE) {
                    int prevRequired = entry.haloBoost == 0
                        ? L1_HALO_BOOST_THRESHOLD
                        : (!entry.useFallbackTopology
                            ? L2_FALLBACK_CONFLICTS_PER_WINDOW
                            : L3_LANE_CONFLICTS_PER_WINDOW);
                    if (entry.conflictWindowCount < prevRequired
                            || tick < entry.conflictWindowStart
                            || tick - entry.conflictWindowStart >= (CONFLICT_WINDOW_TICKS * 2L)) {
                        entry.sustainedConflictWindows = 0;
                    }
                }
                entry.conflictWindowStart = tick;
                entry.conflictWindowCount = 1;
            } else {
                entry.conflictWindowCount++;
            }

            if (entry.haloBoost == 0) {
                if (entry.conflictWindowCount >= L1_HALO_BOOST_THRESHOLD) {
                    entry.haloBoost = 1;
                    entry.conflictWindowStart = Long.MIN_VALUE;
                    entry.conflictWindowCount = 0;
                    entry.sustainedConflictWindows = 0;
                    VERSION.incrementAndGet();
                    LOGGER.info("[PRTS-modcompat] escalated {}:{} haloBoost=1 after {} cross-island conflicts",
                        groupId, domain, L1_HALO_BOOST_THRESHOLD);
                }
                return entry.tier;
            }

            if (!entry.useFallbackTopology) {
                if (entry.conflictWindowCount == L2_FALLBACK_CONFLICTS_PER_WINDOW) {
                    entry.sustainedConflictWindows++;
                    if (entry.sustainedConflictWindows >= L2_FALLBACK_SUSTAINED_WINDOWS) {
                        entry.useFallbackTopology = true;
                        entry.conflictWindowStart = Long.MIN_VALUE;
                        entry.conflictWindowCount = 0;
                        entry.sustainedConflictWindows = 0;
                        VERSION.incrementAndGet();
                        LOGGER.info("[PRTS-modcompat] activated local fallback topology for {}:{} after {} sustained conflict windows",
                            groupId, domain, L2_FALLBACK_SUSTAINED_WINDOWS);
                    }
                }
                return entry.tier;
            }

            if (entry.conflictWindowCount == L3_LANE_CONFLICTS_PER_WINDOW) {
                entry.sustainedConflictWindows++;
                if (entry.sustainedConflictWindows >= L3_LANE_SUSTAINED_WINDOWS) {
                    ModDomain.Tier next = ModDomain.Tier.L1_LANE;
                    if (entry.tier != next) {
                        entry.tier = next;
                        TOTAL_DEMOTIONS.incrementAndGet();
                        VERSION.incrementAndGet();
                    }
                    if (entry.conflictProbeCount < MAX_CONFLICT_PROBES) {
                        entry.conflictDemotedAtTick = tick;
                        HAS_PENDING_PROBES.set(true);
                    }
                    entry.conflictWindowStart = Long.MIN_VALUE;
                    entry.conflictWindowCount = 0;
                    entry.sustainedConflictWindows = 0;
                    LOGGER.warn("[PRTS-modcompat] demoted {}:{} to L1_LANE after {} sustained conflict windows",
                        groupId, domain, L3_LANE_SUSTAINED_WINDOWS);
                    return entry.tier;
                }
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
        for (Map.Entry<String, AtomicReferenceArray<Entry>> e : ENTRIES.entrySet()) {
            AtomicReferenceArray<Entry> arr = e.getValue();
            for (int i = 0; i < arr.length(); i++) {
                Entry entry = arr.get(i);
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
        SERVER_TICK_CLOCK.set(0L);
        LAST_OBSERVED_TICK.set(0L);
        HAS_PENDING_PROBES.set(false);
        VERSION.incrementAndGet();
    }
}
