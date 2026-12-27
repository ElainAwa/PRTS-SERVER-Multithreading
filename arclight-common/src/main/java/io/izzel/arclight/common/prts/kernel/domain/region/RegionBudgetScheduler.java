/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.region;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.world.level.ChunkPos;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Safe-point 128x128 spatial sector time-slice budgeter and per-offender deficit strider.
 * Keeps healthy sectors at 100% admission while smoothly slicing overloaded base sectors by
 * round-robin island cursor and bounding indivisible slow offenders without cross-tick races.
 */
public final class RegionBudgetScheduler {

    private static final Logger LOGGER = LogManager.getLogger(RegionBudgetScheduler.class);

    public static final String SLICING_ENABLED_PROPERTY = "arclight.prts.regionBudgetSlicing";
    public static final String SLICE_BUDGET_MS_PROPERTY = "arclight.prts.regionSliceBudgetMs";
    public static final String OFFENDER_MS_PROPERTY = "arclight.prts.regionOffenderMs";

    static final long WALL_PRESSURE_TRIGGER_NANOS = 28_000_000L;
    static final long SECTOR_GUARANTEED_WALL_NANOS = 10_000_000L;
    static final long COLD_ISLAND_EST_NANOS = 250_000L;
    static final int STALE_EVICT_SIZE_THRESHOLD = 512;
    static final long STALE_EVICT_AGE_TICKS = 600L;
    static final int MAX_ENTRIES_HARD_CAP = 4096;
    private static final long OFFENDER_LOG_INTERVAL_NANOS = 60_000_000_000L;
    private static final String TAG = "§b[PRTS]§r ";

    private static final ConcurrentHashMap<String, WorldBudgetState> WORLDS = new ConcurrentHashMap<>();
    private static final AtomicLong TOTAL_SKIPPED_ISLANDS = new AtomicLong();
    private static final AtomicLong TOTAL_OFFENDER_COOLDOWNS = new AtomicLong();
    private static final AtomicLong TOTAL_WORKER_EMPTY_SCOPES_SKIPPED = new AtomicLong();
    private static final AtomicLong TOTAL_WORKER_SCOPES_EVALUATED = new AtomicLong();

    private RegionBudgetScheduler() {
    }

    /** Returns true when safe-point region budget slicing is active under parallel execution. */
    public static boolean enabled() {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return false;
        }
        String raw = System.getProperty(SLICING_ENABLED_PROPERTY);
        return raw == null || !raw.equalsIgnoreCase("false");
    }

    static long sliceBudgetNanos() {
        int ms = parseClampedInt(SLICE_BUDGET_MS_PROPERTY, 16, 6, 40);
        return ms * 1_000_000L;
    }

    static long offenderThresholdNanos() {
        int ms = parseClampedInt(OFFENDER_MS_PROPERTY, 15, 8, 50);
        return ms * 1_000_000L;
    }

    private static int parseClampedInt(String prop, int defVal, int min, int max) {
        String raw = System.getProperty(prop);
        if (raw == null || raw.isBlank()) {
            return defVal;
        }
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException ignored) {
            return defVal;
        }
    }

    /** Packs a chunk coordinate into its 8x8 chunk (128x128 block) sector key. */
    public static long sectorKeyOfChunk(long chunkPos) {
        return ChunkPos.asLong(ChunkPos.getX(chunkPos) >> 3, ChunkPos.getZ(chunkPos) >> 3);
    }

    /** Selects active islands for one wave tick; returns null when all islands execute (zero overhead). */
    public static boolean[] selectActiveIslands(String worldId, long tickSeq, int islandCount,
                                                long[] anchorChunks, long[] fingerprints,
                                                String[] debugLabels, long[] islandEwmaNanos,
                                                int workerCount) {
        return selectActiveIslandsInternal(worldId, tickSeq, islandCount, anchorChunks,
            fingerprints, debugLabels, islandEwmaNanos, workerCount, false);
    }

    static boolean[] selectActiveIslandsInternal(String worldId, long tickSeq, int islandCount,
                                                 long[] anchorChunks, long[] fingerprints,
                                                 String[] debugLabels, long[] islandEwmaNanos,
                                                 int workerCount, boolean bypassConfigGate) {
        if ((!bypassConfigGate && !enabled()) || worldId == null || islandCount <= 0
                || anchorChunks == null || anchorChunks.length < islandCount
                || fingerprints == null || fingerprints.length < islandCount) {
            return null;
        }
        WorldBudgetState state = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new);
        int effectiveWorkers = Math.max(1, workerCount);
        long sliceBudget = sliceBudgetNanos();
        long offenderThreshold = offenderThresholdNanos();
        synchronized (state) {
            boolean freshTick = state.lastDecisionTick != tickSeq;
            if (freshTick) {
                state.lastDecisionTick = tickSeq;
                state.lastTickDueIslands = islandCount;
                state.lastTickAdmittedIslands = islandCount;
                state.lastTickSlicingActive = false;
                var oit = state.offenders.values().iterator();
                while (oit.hasNext()) {
                    OffenderEntry entry = oit.next();
                    if (entry.debtNanos > 0L) {
                        entry.cooledTick = tickSeq;
                        entry.debtNanos = Math.max(0L, entry.debtNanos - offenderThreshold);
                    }
                }
            }

            boolean anyCooledOffender = false;
            boolean[] cooledMask = null;
            if (!state.offenders.isEmpty()) {
                for (int i = 0; i < islandCount; i++) {
                    OffenderEntry entry = state.offenders.get(fingerprints[i]);
                    if (entry != null) {
                        entry.lastSeenTick = tickSeq;
                        if (entry.cooledTick == tickSeq) {
                            if (cooledMask == null) {
                                cooledMask = new boolean[islandCount];
                            }
                            cooledMask[i] = true;
                            anyCooledOffender = true;
                        }
                    }
                }
            }

            boolean wallPressure = state.worldWaveWallEwmaNanos > WALL_PRESSURE_TRIGGER_NANOS;
            if (!wallPressure) {
                if (!anyCooledOffender) {
                    if (freshTick) {
                        state.pruneStaleIfNeeded(tickSeq);
                    }
                    return null;
                }
                boolean[] activeMask = new boolean[islandCount];
                int admitted = 0;
                int cooledSkipped = 0;
                for (int i = 0; i < islandCount; i++) {
                    if (cooledMask[i]) {
                        cooledSkipped++;
                    } else {
                        activeMask[i] = true;
                        admitted++;
                    }
                }
                if (freshTick) {
                    state.lastTickAdmittedIslands = admitted;
                    state.lastTickSlicingActive = cooledSkipped > 0;
                    if (cooledSkipped > 0) {
                        state.everSliced = true;
                        TOTAL_OFFENDER_COOLDOWNS.addAndGet(cooledSkipped);
                        TOTAL_SKIPPED_ISLANDS.addAndGet(cooledSkipped);
                    }
                    state.pruneStaleIfNeeded(tickSeq);
                }
                return cooledSkipped > 0 ? activeMask : null;
            }

            Long2ObjectOpenHashMap<IntArrayList> grouped = new Long2ObjectOpenHashMap<>(16);
            for (int i = 0; i < islandCount; i++) {
                long sk = sectorKeyOfChunk(anchorChunks[i]);
                IntArrayList list = grouped.get(sk);
                if (list == null) {
                    list = new IntArrayList(4);
                    grouped.put(sk, list);
                }
                list.add(i);
            }

            boolean[] activeMask = new boolean[islandCount];
            int totalAdmitted = 0;
            int totalSkipped = 0;
            int offenderSkipped = 0;
            int overloadedSectors = 0;

            var git = grouped.long2ObjectEntrySet().fastIterator();
            while (git.hasNext()) {
                var entry = git.next();
                long sk = entry.getLongKey();
                IntArrayList idxs = entry.getValue();
                int sCount = idxs.size();
                long sumCpu = 0L;
                long maxIsland = 0L;
                String topLabel = "";
                for (int k = 0; k < sCount; k++) {
                    int idx = idxs.getInt(k);
                    long est = estimateIslandNanos(islandEwmaNanos, idx);
                    sumCpu += est;
                    if (est > maxIsland) {
                        maxIsland = est;
                        if (debugLabels != null && idx < debugLabels.length && debugLabels[idx] != null) {
                            topLabel = debugLabels[idx];
                        }
                    }
                }
                SectorBucket bucket = state.sectors.get(sk);
                if (bucket == null) {
                    bucket = new SectorBucket(sk);
                    state.sectors.put(sk, bucket);
                }
                bucket.lastSeenTick = tickSeq;
                bucket.lastIslandCount = sCount;
                bucket.ewmaTotalCpuNanos = bucket.ewmaTotalCpuNanos == 0L
                    ? sumCpu : ((bucket.ewmaTotalCpuNanos * 7L + sumCpu) >>> 3);
                long sectorWallEst = Math.max(maxIsland, sumCpu / effectiveWorkers);
                bucket.lastWallEstNanos = sectorWallEst;
                if (!topLabel.isEmpty()) {
                    bucket.topLabel = topLabel;
                }

                if (sectorWallEst <= SECTOR_GUARANTEED_WALL_NANOS) {
                    int admittedHere = 0;
                    for (int k = 0; k < sCount; k++) {
                        int idx = idxs.getInt(k);
                        if (cooledMask != null && cooledMask[idx]) {
                            offenderSkipped++;
                            totalSkipped++;
                        } else {
                            activeMask[idx] = true;
                            admittedHere++;
                            totalAdmitted++;
                        }
                    }
                    bucket.updateAdmittedRatio(admittedHere, sCount);
                    bucket.lastTickSliced = admittedHere < sCount;
                    continue;
                }

                overloadedSectors++;
                long mult = Math.max(1, Math.min(effectiveWorkers, sCount));
                long cpuBudget = Math.max(sliceBudget, Math.min(sliceBudget * 4L, sliceBudget * mult));
                int start = Math.floorMod(bucket.rotationCursor, sCount);
                int admittedHere = 0;
                int cooledHere = 0;
                long admittedCpu = 0L;
                int nextCursor = start;
                for (int k = 0; k < sCount; k++) {
                    int pos = (start + k) % sCount;
                    int idx = idxs.getInt(pos);
                    if (cooledMask != null && cooledMask[idx]) {
                        cooledHere++;
                        continue;
                    }
                    long est = estimateIslandNanos(islandEwmaNanos, idx);
                    if (admittedHere == 0 || admittedCpu + est <= cpuBudget) {
                        activeMask[idx] = true;
                        admittedCpu += est;
                        admittedHere++;
                        nextCursor = (pos + 1) % sCount;
                    } else {
                        nextCursor = pos;
                        break;
                    }
                }
                int skippedHere = sCount - admittedHere;
                totalAdmitted += admittedHere;
                totalSkipped += skippedHere;
                offenderSkipped += cooledHere;
                if (freshTick && admittedHere > 0 && admittedHere < sCount) {
                    bucket.rotationCursor = nextCursor;
                }
                bucket.updateAdmittedRatio(admittedHere, sCount);
                bucket.lastTickSliced = skippedHere > 0;
            }

            if (freshTick) {
                state.lastTickDueIslands = islandCount;
                state.lastTickAdmittedIslands = totalAdmitted;
                state.lastTickOverloadedSectors = overloadedSectors;
                state.lastTickSlicingActive = totalSkipped > 0;
                if (totalSkipped > 0) {
                    state.everSliced = true;
                    TOTAL_SKIPPED_ISLANDS.addAndGet(totalSkipped);
                }
                if (offenderSkipped > 0) {
                    TOTAL_OFFENDER_COOLDOWNS.addAndGet(offenderSkipped);
                }
                state.pruneStaleIfNeeded(tickSeq);
            }
            return totalSkipped > 0 ? activeMask : null;
        }
    }

    private static long estimateIslandNanos(long[] islandEwmaNanos, int idx) {
        if (islandEwmaNanos == null || idx >= islandEwmaNanos.length) {
            return COLD_ISLAND_EST_NANOS;
        }
        long v = islandEwmaNanos[idx];
        return v > 0L ? v : COLD_ISLAND_EST_NANOS;
    }

    /** Records measured BE wave wall-clock time for {@code worldId} to drive pressure triggering. */
    public static void recordWaveWallClock(String worldId, long wallNanos) {
        if (worldId == null || wallNanos <= 0L) {
            return;
        }
        WorldBudgetState state = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new);
        synchronized (state) {
            long prev = state.worldWaveWallEwmaNanos;
            state.worldWaveWallEwmaNanos = prev == 0L ? wallNanos : ((prev * 7L + wallNanos) >>> 3);
        }
    }

    /** Records actual single-island execution cost; accumulates bounded deficit debt for slow offenders. */
    public static void recordIslandActual(String worldId, long tickSeq, long anchorChunk,
                                          long fingerprint, String debugLabel, long elapsedNanos) {
        if (worldId == null || elapsedNanos <= 0L) {
            return;
        }
        long threshold = offenderThresholdNanos();
        if (elapsedNanos <= threshold) {
            return;
        }
        WorldBudgetState state = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new);
        long now = System.nanoTime();
        boolean shouldWarn = false;
        long warnEwmaNanos = elapsedNanos;
        int warnStride = 1;
        synchronized (state) {
            OffenderEntry entry = state.offenders.get(fingerprint);
            if (entry == null) {
                entry = new OffenderEntry(fingerprint, anchorChunk, debugLabel);
                state.offenders.put(fingerprint, entry);
            }
            entry.lastSeenTick = tickSeq;
            entry.ewmaNanos = entry.ewmaNanos == 0L
                ? elapsedNanos : ((entry.ewmaNanos * 3L + elapsedNanos) >>> 2);
            if (debugLabel != null && !debugLabel.isEmpty()) {
                entry.label = debugLabel;
            }
            long credit = (threshold * 4L) / 5L;
            long added = Math.max(1L, elapsedNanos - credit);
            long maxDebt = threshold * 3L;
            entry.debtNanos = Math.min(maxDebt, entry.debtNanos + added);
            if (now - entry.lastWarnNanos >= OFFENDER_LOG_INTERVAL_NANOS) {
                entry.lastWarnNanos = now;
                shouldWarn = true;
                warnEwmaNanos = entry.ewmaNanos;
                warnStride = 1 + (int) Math.min(3L, (entry.debtNanos + threshold - 1L) / threshold);
            }
            state.pruneStaleIfNeeded(tickSeq);
        }
        if (shouldWarn) {
            int bx = (ChunkPos.getX(anchorChunk) << 4) + 8;
            int bz = (ChunkPos.getZ(anchorChunk) << 4) + 8;
            LOGGER.warn("[PRTS-region-budget] Slow island offender in {} at (~{}, ~) [{}]: ewma={} ms, stride=1/{} ticks",
                worldId, bx, bz, String.format("%.2f", warnEwmaNanos / 1_000_000.0d), warnStride);
        }
    }

    /** Tracks how many empty ModWaveScopes were bypassed on host via worker-owned reclamation. */
    public static void recordWorkerReclaimScopes(int skippedEmpty, int totalEvaluated) {
        if (skippedEmpty > 0) {
            TOTAL_WORKER_EMPTY_SCOPES_SKIPPED.addAndGet(skippedEmpty);
        }
        if (totalEvaluated > 0) {
            TOTAL_WORKER_SCOPES_EVALUATED.addAndGet(totalEvaluated);
        }
    }

    /** Clears all budget state for an unloaded dimension. */
    public static void evictWorld(String worldId) {
        if (worldId != null) {
            WORLDS.remove(worldId);
        }
    }

    /** Clears all cached budget state across worlds (used by tests and server shutdown). */
    public static void resetAll() {
        WORLDS.clear();
        TOTAL_SKIPPED_ISLANDS.set(0L);
        TOTAL_OFFENDER_COOLDOWNS.set(0L);
        TOTAL_WORKER_EMPTY_SCOPES_SKIPPED.set(0L);
        TOTAL_WORKER_SCOPES_EVALUATED.set(0L);
    }

    /** Builds honest operator diagnostic lines for {@code /prts kernel modcompat}. */
    public static List<String> diagnosticLines() {
        List<String> lines = new ArrayList<>(4);
        boolean active = enabled();
        long skipped = TOTAL_SKIPPED_ISLANDS.get();
        long offenderSkips = TOTAL_OFFENDER_COOLDOWNS.get();
        long emptySkipped = TOTAL_WORKER_EMPTY_SCOPES_SKIPPED.get();
        long totalEval = TOTAL_WORKER_SCOPES_EVALUATED.get();

        boolean anySliced = skipped > 0L || offenderSkips > 0L;
        int totalSectors = 0;
        int overloaded = 0;
        int lastAdmitted = 0;
        int lastDue = 0;
        List<SectorDiag> topSectors = new ArrayList<>(4);

        for (Map.Entry<String, WorldBudgetState> e : WORLDS.entrySet()) {
            WorldBudgetState state = e.getValue();
            synchronized (state) {
                if (state.everSliced || state.lastTickSlicingActive) {
                    anySliced = true;
                }
                totalSectors += state.sectors.size();
                overloaded += state.lastTickOverloadedSectors;
                lastAdmitted += state.lastTickAdmittedIslands;
                lastDue += state.lastTickDueIslands;
                var sit = state.sectors.values().iterator();
                while (sit.hasNext()) {
                    SectorBucket b = sit.next();
                    if (b.lastWallEstNanos > 0L) {
                        topSectors.add(new SectorDiag(state.worldId, b.sectorKey,
                            b.lastWallEstNanos, b.ewmaAdmittedRatio, b.lastTickSliced, b.topLabel));
                    }
                }
            }
        }

        String mode = !active ? "DISABLED" : (anySliced ? "SAFE_SLICING" : "FULL_PASSTHROUGH");
        String emptyPct = totalEval > 0L
            ? String.format("%.1f%%", (emptySkipped * 100.0d) / totalEval) : "0.0%";
        lines.add(TAG + "§7RegionBudget: §fmode=" + mode
            + " §7| sectors=§f" + totalSectors + " §7(overloaded=§f" + overloaded + "§7)"
            + " | admitted/due=§f" + lastAdmitted + "/" + lastDue
            + " §7| skipped=§f" + skipped + " §7(offenders=§f" + offenderSkips + "§7)"
            + " | workerEmptySkip=§f" + emptyPct);

        if (!topSectors.isEmpty()) {
            topSectors.sort((a, b) -> Long.compare(b.wallEstNanos, a.wallEstNanos));
            int limit = Math.min(3, topSectors.size());
            for (int i = 0; i < limit; i++) {
                SectorDiag d = topSectors.get(i);
                int scx = ChunkPos.getX(d.sectorKey) << 3;
                int scz = ChunkPos.getZ(d.sectorKey) << 3;
                double effTps = Math.max(0.0d, Math.min(20.0d, 20.0d * d.admittedRatio));
                lines.add(TAG + "  §8- §f" + d.worldId + " §7chunk[" + scx + ".." + (scx + 7)
                    + "," + scz + ".." + (scz + 7) + "] wallEst=§f"
                    + String.format("%.1fms", d.wallEstNanos / 1_000_000.0d)
                    + " §7effTPS=§f" + String.format("%.1f", effTps)
                    + (d.sliced ? " §e[SLICED]" : " §a[FULL]")
                    + (d.label.isEmpty() ? "" : " §7(" + d.label + ")"));
            }
        }
        return lines;
    }

    private record SectorDiag(String worldId, long sectorKey, long wallEstNanos,
                              double admittedRatio, boolean sliced, String label) {
    }

    private static final class SectorBucket {
        final long sectorKey;
        long ewmaTotalCpuNanos;
        long lastWallEstNanos;
        int rotationCursor;
        int lastIslandCount;
        long lastSeenTick;
        double ewmaAdmittedRatio = 1.0d;
        boolean lastTickSliced;
        String topLabel = "";

        SectorBucket(long sectorKey) {
            this.sectorKey = sectorKey;
        }

        void updateAdmittedRatio(int admitted, int total) {
            double sample = total > 0 ? ((double) admitted / total) : 1.0d;
            this.ewmaAdmittedRatio = this.ewmaAdmittedRatio * 0.75d + sample * 0.25d;
        }
    }

    private static final class OffenderEntry {
        final long fingerprint;
        final long anchorChunk;
        String label;
        long ewmaNanos;
        long debtNanos;
        long cooledTick = Long.MIN_VALUE;
        long lastSeenTick;
        long lastWarnNanos;

        OffenderEntry(long fingerprint, long anchorChunk, String label) {
            this.fingerprint = fingerprint;
            this.anchorChunk = anchorChunk;
            this.label = label == null ? "" : label;
        }
    }

    private static final class WorldBudgetState {
        final String worldId;
        final Long2ObjectOpenHashMap<SectorBucket> sectors = new Long2ObjectOpenHashMap<>(32);
        final Long2ObjectOpenHashMap<OffenderEntry> offenders = new Long2ObjectOpenHashMap<>(16);
        long worldWaveWallEwmaNanos;
        long lastDecisionTick = Long.MIN_VALUE;
        int lastTickDueIslands;
        int lastTickAdmittedIslands;
        int lastTickOverloadedSectors;
        boolean lastTickSlicingActive;
        boolean everSliced;

        WorldBudgetState(String worldId) {
            this.worldId = worldId;
        }

        void pruneStaleIfNeeded(long currentTick) {
            if (sectors.size() > STALE_EVICT_SIZE_THRESHOLD) {
                var it = sectors.long2ObjectEntrySet().fastIterator();
                while (it.hasNext()) {
                    var e = it.next();
                    if (currentTick - e.getValue().lastSeenTick > STALE_EVICT_AGE_TICKS) {
                        it.remove();
                    }
                }
                if (sectors.size() > MAX_ENTRIES_HARD_CAP) {
                    evictOldestSectors(sectors.size() - (MAX_ENTRIES_HARD_CAP >>> 1));
                }
            }
            if (offenders.size() > STALE_EVICT_SIZE_THRESHOLD) {
                var it = offenders.long2ObjectEntrySet().fastIterator();
                while (it.hasNext()) {
                    var e = it.next();
                    if (currentTick - e.getValue().lastSeenTick > STALE_EVICT_AGE_TICKS) {
                        it.remove();
                    }
                }
                if (offenders.size() > MAX_ENTRIES_HARD_CAP) {
                    evictOldestOffenders(offenders.size() - (MAX_ENTRIES_HARD_CAP >>> 1));
                }
            }
        }

        private void evictOldestSectors(int toRemove) {
            if (toRemove <= 0 || sectors.isEmpty()) {
                return;
            }
            SectorBucket[] all = sectors.values().toArray(new SectorBucket[0]);
            Arrays.sort(all, (a, b) -> Long.compare(a.lastSeenTick, b.lastSeenTick));
            int limit = Math.min(toRemove, all.length);
            for (int i = 0; i < limit; i++) {
                sectors.remove(all[i].sectorKey);
            }
        }

        private void evictOldestOffenders(int toRemove) {
            if (toRemove <= 0 || offenders.isEmpty()) {
                return;
            }
            OffenderEntry[] all = offenders.values().toArray(new OffenderEntry[0]);
            Arrays.sort(all, (a, b) -> Long.compare(a.lastSeenTick, b.lastSeenTick));
            int limit = Math.min(toRemove, all.length);
            for (int i = 0; i < limit; i++) {
                offenders.remove(all[i].fingerprint);
            }
        }
    }
}
