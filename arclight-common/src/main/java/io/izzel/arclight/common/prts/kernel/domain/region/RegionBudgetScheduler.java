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
 * Safe-point 128x128 spatial sector time-slice budgeter and per-offender deficit strider
 * supporting isolated BlockEntity and Entity domains with global-tick pressure hysteresis
 * and Max-Min fair-share sector water-filling.
 */
public final class RegionBudgetScheduler {

    private static final Logger LOGGER = LogManager.getLogger(RegionBudgetScheduler.class);

    public static final int DOMAIN_BLOCK_ENTITY = 0;
    public static final int DOMAIN_ENTITY = 1;
    private static final int DOMAIN_COUNT = 2;

    public static final String SLICING_ENABLED_PROPERTY = "arclight.prts.regionBudgetSlicing";
    public static final String SLICE_BUDGET_MS_PROPERTY = "arclight.prts.regionSliceBudgetMs";
    public static final String OFFENDER_MS_PROPERTY = "arclight.prts.regionOffenderMs";
    public static final String GLOBAL_TICK_TRIGGER_MS_PROPERTY = "arclight.prts.regionGlobalTickTriggerMs";

    static final long WALL_PRESSURE_TRIGGER_NANOS = 28_000_000L;
    static final long ENTITY_WALL_PRESSURE_TRIGGER_NANOS = 22_000_000L;
    static final long BE_EXIT_WALL_NANOS = 20_000_000L;
    static final long ENTITY_EXIT_WALL_NANOS = 15_000_000L;
    static final long BE_HEALTHY_SECTOR_CPU_FLOOR_NANOS = 6_000_000L;
    static final long ENTITY_HEALTHY_SECTOR_CPU_FLOOR_NANOS = 5_000_000L;
    static final long HEALTHY_SECTOR_MAX_ISLAND_NANOS = 10_000_000L;
    static final long MIN_HEAVY_SECTOR_BUDGET_NANOS = 4_000_000L;
    static final long LATCH_MIN_HOLD_TICKS = 40L;
    static final long COLD_ISLAND_EST_NANOS = 250_000L;
    static final int STALE_EVICT_SIZE_THRESHOLD = 512;
    static final long STALE_EVICT_AGE_TICKS = 600L;
    static final int MAX_ENTRIES_HARD_CAP = 4096;
    private static final long GLOBAL_WARN_INTERVAL_NANOS = 300_000_000_000L;
    private static final String TAG = "§b[PRTS]§r ";

    private static final ConcurrentHashMap<String, WorldBudgetState> WORLDS = new ConcurrentHashMap<>();
    private static final AtomicLong GLOBAL_TICK_WALL_EWMA_NANOS = new AtomicLong();
    private static final AtomicLong LAST_GLOBAL_WARN_NANOS = new AtomicLong();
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

    static long globalTickTriggerNanos() {
        int ms = parseClampedInt(GLOBAL_TICK_TRIGGER_MS_PROPERTY, 45, 25, 100);
        return ms * 1_000_000L;
    }

    static long globalTickExitNanos(long triggerNanos) {
        long band = Math.max(5_000_000L, (triggerNanos * 2L) / 9L);
        return Math.max(20_000_000L, triggerNanos - band);
    }

    private static long domainTargetWallNanos(int domainId) {
        long base = sliceBudgetNanos();
        return domainId == DOMAIN_ENTITY ? Math.max(6_000_000L, (base * 3L) >>> 2) : base;
    }

    private static long domainWallTriggerNanos(int domainId) {
        return domainId == DOMAIN_ENTITY ? ENTITY_WALL_PRESSURE_TRIGGER_NANOS : WALL_PRESSURE_TRIGGER_NANOS;
    }

    private static long domainExitWallNanos(int domainId) {
        return domainId == DOMAIN_ENTITY ? ENTITY_EXIT_WALL_NANOS : BE_EXIT_WALL_NANOS;
    }

    private static long healthySectorCpuFloorNanos(int domainId) {
        return domainId == DOMAIN_ENTITY ? ENTITY_HEALTHY_SECTOR_CPU_FLOOR_NANOS : BE_HEALTHY_SECTOR_CPU_FLOOR_NANOS;
    }

    private static int normalizeDomain(int domainId) {
        return domainId == DOMAIN_ENTITY ? DOMAIN_ENTITY : DOMAIN_BLOCK_ENTITY;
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

    /** Records active server tickChildren wall-clock time (excluding inter-tick sleep). */
    public static void recordGlobalTickWallClock(long wallNanos) {
        if (wallNanos <= 0L) {
            return;
        }
        while (true) {
            long prev = GLOBAL_TICK_WALL_EWMA_NANOS.get();
            long next = prev == 0L ? wallNanos : ((prev * 7L + wallNanos) >>> 3);
            if (GLOBAL_TICK_WALL_EWMA_NANOS.compareAndSet(prev, next)) {
                return;
            }
        }
    }

    /** Returns the current rolling EWMA of active server tick wall-clock time in nanoseconds. */
    public static long globalTickWallEwmaNanos() {
        return GLOBAL_TICK_WALL_EWMA_NANOS.get();
    }

    /** Packs a chunk coordinate into its 8x8 chunk (128x128 block) sector key. */
    public static long sectorKeyOfChunk(long chunkPos) {
        return ChunkPos.asLong(ChunkPos.getX(chunkPos) >> 3, ChunkPos.getZ(chunkPos) >> 3);
    }

    /** Selects active BlockEntity islands for one wave tick; returns null when all execute. */
    public static boolean[] selectActiveIslands(String worldId, long tickSeq, int islandCount,
                                                long[] anchorChunks, long[] fingerprints,
                                                String[] debugLabels, long[] islandEwmaNanos,
                                                int workerCount) {
        return selectActiveIslandsInternal(worldId, DOMAIN_BLOCK_ENTITY, tickSeq, islandCount,
            anchorChunks, fingerprints, debugLabels, islandEwmaNanos, workerCount, false);
    }

    /** Selects active islands for {@code domainId} ({@link #DOMAIN_BLOCK_ENTITY} or {@link #DOMAIN_ENTITY}). */
    public static boolean[] selectActiveIslands(String worldId, int domainId, long tickSeq,
                                                int islandCount, long[] anchorChunks,
                                                long[] fingerprints, String[] debugLabels,
                                                long[] islandEwmaNanos, int workerCount) {
        return selectActiveIslandsInternal(worldId, domainId, tickSeq, islandCount,
            anchorChunks, fingerprints, debugLabels, islandEwmaNanos, workerCount, false);
    }

    static boolean[] selectActiveIslandsInternal(String worldId, long tickSeq, int islandCount,
                                                 long[] anchorChunks, long[] fingerprints,
                                                 String[] debugLabels, long[] islandEwmaNanos,
                                                 int workerCount, boolean bypassConfigGate) {
        return selectActiveIslandsInternal(worldId, DOMAIN_BLOCK_ENTITY, tickSeq, islandCount,
            anchorChunks, fingerprints, debugLabels, islandEwmaNanos, workerCount, bypassConfigGate);
    }

    static boolean[] selectActiveIslandsInternal(String worldId, int domainId, long tickSeq,
                                                 int islandCount, long[] anchorChunks,
                                                 long[] fingerprints, String[] debugLabels,
                                                 long[] islandEwmaNanos, int workerCount,
                                                 boolean bypassConfigGate) {
        if ((!bypassConfigGate && !enabled()) || worldId == null || islandCount <= 0
                || anchorChunks == null || anchorChunks.length < islandCount
                || fingerprints == null || fingerprints.length < islandCount) {
            return null;
        }
        int dom = normalizeDomain(domainId);
        WorldBudgetState world = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new);
        DomainBudgetState ds = world.domains[dom];
        int effectiveWorkers = Math.max(1, workerCount);
        long offenderThreshold = offenderThresholdNanos();
        long globalWall = GLOBAL_TICK_WALL_EWMA_NANOS.get();
        long globalTrigger = globalTickTriggerNanos();
        long globalExit = globalTickExitNanos(globalTrigger);
        long domainTrigger = domainWallTriggerNanos(dom);
        long domainExit = domainExitWallNanos(dom);
        long healthyFloor = healthySectorCpuFloorNanos(dom);
        long domainTarget = domainTargetWallNanos(dom);

        synchronized (ds) {
            boolean freshTick = ds.lastDecisionTick != tickSeq;
            if (freshTick) {
                ds.lastDecisionTick = tickSeq;
                ds.lastTickDueIslands = islandCount;
                ds.lastTickAdmittedIslands = islandCount;
                ds.lastTickOverloadedSectors = 0;
                ds.lastTickSlicingActive = false;
                var oit = ds.offenders.values().iterator();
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
            if (!ds.offenders.isEmpty()) {
                for (int i = 0; i < islandCount; i++) {
                    OffenderEntry entry = ds.offenders.get(fingerprints[i]);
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

            boolean triggerPressure = globalWall > globalTrigger || ds.waveWallEwmaNanos > domainTrigger;
            if (triggerPressure) {
                ds.slicingLatched = true;
                long holdUntil = tickSeq + LATCH_MIN_HOLD_TICKS;
                if (holdUntil > ds.latchHoldUntilTick) {
                    ds.latchHoldUntilTick = holdUntil;
                }
            }

            if (!ds.slicingLatched) {
                return finishNonSliced(ds, freshTick, tickSeq, islandCount, anyCooledOffender, cooledMask);
            }

            long[] estNanos = new long[islandCount];
            long totalDueCpu = 0L;
            long maxDueIsland = 0L;
            for (int i = 0; i < islandCount; i++) {
                long est = estimateIslandNanos(ds, islandEwmaNanos, fingerprints, i, tickSeq);
                estNanos[i] = est;
                totalDueCpu += est;
                if (est > maxDueIsland) {
                    maxDueIsland = est;
                }
            }

            if (!triggerPressure && tickSeq >= ds.latchHoldUntilTick && globalWall <= globalExit) {
                long unslicedDemandWallEst = Math.max(maxDueIsland, totalDueCpu / effectiveWorkers);
                if (unslicedDemandWallEst <= domainExit) {
                    ds.slicingLatched = false;
                    return finishNonSliced(ds, freshTick, tickSeq, islandCount, anyCooledOffender, cooledMask);
                }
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
            long healthyCpuUsed = 0L;
            List<HeavySectorPlan> heavySectors = null;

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
                    long est = estNanos[idx];
                    sumCpu += est;
                    if (est > maxIsland) {
                        maxIsland = est;
                        if (debugLabels != null && idx < debugLabels.length && debugLabels[idx] != null) {
                            topLabel = debugLabels[idx];
                        }
                    }
                }
                SectorBucket bucket = ds.sectors.get(sk);
                if (bucket == null) {
                    bucket = new SectorBucket(sk);
                    ds.sectors.put(sk, bucket);
                }
                bucket.lastSeenTick = tickSeq;
                bucket.lastIslandCount = sCount;
                bucket.ewmaTotalCpuNanos = bucket.ewmaTotalCpuNanos == 0L
                    ? sumCpu : ((bucket.ewmaTotalCpuNanos * 7L + sumCpu) >>> 3);
                bucket.lastSumCpuNanos = sumCpu;
                bucket.lastMaxIslandNanos = maxIsland;
                if (!topLabel.isEmpty()) {
                    bucket.topLabel = topLabel;
                }

                if (sumCpu <= healthyFloor && maxIsland <= HEALTHY_SECTOR_MAX_ISLAND_NANOS) {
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
                            healthyCpuUsed += estNanos[idx];
                        }
                    }
                    bucket.updateAdmittedRatio(admittedHere, sCount);
                    bucket.lastTickSliced = admittedHere < sCount;
                } else {
                    if (heavySectors == null) {
                        heavySectors = new ArrayList<>(8);
                    }
                    heavySectors.add(new HeavySectorPlan(bucket, idxs, sumCpu));
                }
            }

            if (heavySectors != null && !heavySectors.isEmpty()) {
                int hCount = heavySectors.size();
                if (hCount > 1) {
                    heavySectors.sort((a, b) -> Long.compare(a.sumCpu, b.sumCpu));
                }
                long globalDomainCpuBudget = domainTarget * effectiveWorkers;
                long remainingCpuBudget = Math.max(domainTarget, globalDomainCpuBudget - healthyCpuUsed);
                long singleSectorCap = domainTarget * Math.max(1, Math.min(effectiveWorkers, 2));

                for (int h = 0; h < hCount; h++) {
                    HeavySectorPlan plan = heavySectors.get(h);
                    SectorBucket bucket = plan.bucket;
                    IntArrayList idxs = plan.idxs;
                    int sCount = idxs.size();
                    long fairShare = remainingCpuBudget / (hCount - h);
                    long sectorBudget = Math.max(MIN_HEAVY_SECTOR_BUDGET_NANOS,
                        Math.min(singleSectorCap, fairShare));

                    if (plan.sumCpu <= sectorBudget) {
                        int admittedHere = 0;
                        long admittedCpu = 0L;
                        for (int k = 0; k < sCount; k++) {
                            int idx = idxs.getInt(k);
                            if (cooledMask != null && cooledMask[idx]) {
                                offenderSkipped++;
                                totalSkipped++;
                            } else {
                                activeMask[idx] = true;
                                admittedHere++;
                                totalAdmitted++;
                                admittedCpu += estNanos[idx];
                            }
                        }
                        remainingCpuBudget = Math.max(0L, remainingCpuBudget - admittedCpu);
                        bucket.updateAdmittedRatio(admittedHere, sCount);
                        bucket.lastTickSliced = admittedHere < sCount;
                        continue;
                    }

                    overloadedSectors++;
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
                        long est = estNanos[idx];
                        if (admittedHere == 0 || admittedCpu + est <= sectorBudget) {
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
                    remainingCpuBudget = Math.max(0L, remainingCpuBudget - admittedCpu);
                    if (freshTick && admittedHere > 0 && admittedHere < sCount) {
                        bucket.rotationCursor = nextCursor;
                    }
                    bucket.updateAdmittedRatio(admittedHere, sCount);
                    bucket.lastTickSliced = skippedHere > 0;
                }
            }

            if (freshTick) {
                ds.lastTickDueIslands = islandCount;
                ds.lastTickAdmittedIslands = totalAdmitted;
                ds.lastTickOverloadedSectors = overloadedSectors;
                ds.lastTickSlicingActive = totalSkipped > 0;
                if (totalSkipped > 0) {
                    ds.everSliced = true;
                    TOTAL_SKIPPED_ISLANDS.addAndGet(totalSkipped);
                }
                if (offenderSkipped > 0) {
                    TOTAL_OFFENDER_COOLDOWNS.addAndGet(offenderSkipped);
                }
                ds.pruneStaleIfNeeded(tickSeq);
            }
            return totalSkipped > 0 ? activeMask : null;
        }
    }

    private static boolean[] finishNonSliced(DomainBudgetState ds, boolean freshTick, long tickSeq,
                                             int islandCount, boolean anyCooledOffender,
                                             boolean[] cooledMask) {
        if (!anyCooledOffender) {
            if (freshTick) {
                ds.pruneStaleIfNeeded(tickSeq);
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
            ds.lastTickAdmittedIslands = admitted;
            ds.lastTickSlicingActive = cooledSkipped > 0;
            if (cooledSkipped > 0) {
                ds.everSliced = true;
                TOTAL_OFFENDER_COOLDOWNS.addAndGet(cooledSkipped);
                TOTAL_SKIPPED_ISLANDS.addAndGet(cooledSkipped);
            }
            ds.pruneStaleIfNeeded(tickSeq);
        }
        return cooledSkipped > 0 ? activeMask : null;
    }

    private static long estimateIslandNanos(DomainBudgetState ds, long[] islandEwmaNanos,
                                            long[] fingerprints, int idx, long tickSeq) {
        if (islandEwmaNanos != null && idx < islandEwmaNanos.length) {
            long v = islandEwmaNanos[idx];
            if (v > 0L) {
                return v;
            }
        }
        IslandCostEntry cached = ds.fingerprintEwma.get(fingerprints[idx]);
        if (cached != null && cached.ewmaNanos > 0L) {
            cached.lastSeenTick = tickSeq;
            return cached.ewmaNanos;
        }
        return COLD_ISLAND_EST_NANOS;
    }

    /** Records measured BlockEntity wave wall-clock time for {@code worldId}. */
    public static void recordWaveWallClock(String worldId, long wallNanos) {
        recordWaveWallClock(worldId, DOMAIN_BLOCK_ENTITY, wallNanos);
    }

    /** Records measured wave wall-clock time for {@code worldId} and {@code domainId}. */
    public static void recordWaveWallClock(String worldId, int domainId, long wallNanos) {
        if (worldId == null || wallNanos <= 0L) {
            return;
        }
        DomainBudgetState ds = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new)
            .domains[normalizeDomain(domainId)];
        synchronized (ds) {
            long prev = ds.waveWallEwmaNanos;
            ds.waveWallEwmaNanos = prev == 0L ? wallNanos : ((prev * 7L + wallNanos) >>> 3);
        }
    }

    /** Records actual single-island BlockEntity execution cost and offender deficit debt. */
    public static void recordIslandActual(String worldId, long tickSeq, long anchorChunk,
                                          long fingerprint, String debugLabel, long elapsedNanos) {
        recordIslandActual(worldId, DOMAIN_BLOCK_ENTITY, tickSeq, anchorChunk,
            fingerprint, debugLabel, elapsedNanos);
    }

    /** Records actual single-island execution cost for {@code domainId}; updates bounded per-fingerprint
     * EWMA unconditionally and accumulates deficit debt only above the offender threshold. */
    public static void recordIslandActual(String worldId, int domainId, long tickSeq,
                                          long anchorChunk, long fingerprint, String debugLabel,
                                          long elapsedNanos) {
        if (worldId == null || elapsedNanos <= 0L) {
            return;
        }
        DomainBudgetState ds = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new)
            .domains[normalizeDomain(domainId)];
        long threshold = offenderThresholdNanos();
        boolean isOffender = elapsedNanos > threshold;
        long warnEwmaNanos = elapsedNanos;
        int warnStride = 1;
        String warnLabel = debugLabel != null ? debugLabel : "";

        synchronized (ds) {
            IslandCostEntry cost = ds.fingerprintEwma.get(fingerprint);
            if (cost == null) {
                cost = new IslandCostEntry(fingerprint);
                ds.fingerprintEwma.put(fingerprint, cost);
            }
            cost.lastSeenTick = tickSeq;
            cost.ewmaNanos = cost.ewmaNanos == 0L
                ? elapsedNanos : ((cost.ewmaNanos * 3L + elapsedNanos) >>> 2);

            if (isOffender) {
                OffenderEntry entry = ds.offenders.get(fingerprint);
                if (entry == null) {
                    entry = new OffenderEntry(fingerprint, anchorChunk, debugLabel);
                    ds.offenders.put(fingerprint, entry);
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
                warnEwmaNanos = entry.ewmaNanos;
                warnStride = 1 + (int) Math.min(3L, (entry.debtNanos + threshold - 1L) / threshold);
                warnLabel = entry.label;
            }
            ds.pruneStaleIfNeeded(tickSeq);
        }

        if (isOffender) {
            int bx = (ChunkPos.getX(anchorChunk) << 4) + 8;
            int bz = (ChunkPos.getZ(anchorChunk) << 4) + 8;
            String msStr = String.format("%.2f", warnEwmaNanos / 1_000_000.0d);
            LOGGER.debug("[PRTS-region-budget] Slow island offender in {} at (~{}, ~{}) [{}]: ewma={} ms, stride=1/{} ticks",
                worldId, bx, bz, warnLabel, msStr, warnStride);
            if (KernelSettings.diagnosticsLogging()) {
                long now = System.nanoTime();
                long last = LAST_GLOBAL_WARN_NANOS.get();
                if ((last == 0L || now - last >= GLOBAL_WARN_INTERVAL_NANOS)
                        && LAST_GLOBAL_WARN_NANOS.compareAndSet(last, now)) {
                    LOGGER.info("[PRTS-region-budget] Slow island offender in {} at (~{}, ~{}) [{}]: ewma={} ms, stride=1/{} ticks",
                        worldId, bx, bz, warnLabel, msStr, warnStride);
                }
            }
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
        GLOBAL_TICK_WALL_EWMA_NANOS.set(0L);
        LAST_GLOBAL_WARN_NANOS.set(0L);
        TOTAL_SKIPPED_ISLANDS.set(0L);
        TOTAL_OFFENDER_COOLDOWNS.set(0L);
        TOTAL_WORKER_EMPTY_SCOPES_SKIPPED.set(0L);
        TOTAL_WORKER_SCOPES_EVALUATED.set(0L);
    }

    /** Builds honest operator diagnostic lines for {@code /prts kernel modcompat}. */
    public static List<String> diagnosticLines() {
        List<String> lines = new ArrayList<>(5);
        boolean active = enabled();
        long skipped = TOTAL_SKIPPED_ISLANDS.get();
        long offenderSkips = TOTAL_OFFENDER_COOLDOWNS.get();
        long emptySkipped = TOTAL_WORKER_EMPTY_SCOPES_SKIPPED.get();
        long totalEval = TOTAL_WORKER_SCOPES_EVALUATED.get();
        long tickEwma = GLOBAL_TICK_WALL_EWMA_NANOS.get();

        boolean anySliced = skipped > 0L || offenderSkips > 0L;
        int totalSectors = 0;
        int beOverloaded = 0;
        int beAdmitted = 0;
        int beDue = 0;
        int entOverloaded = 0;
        int entAdmitted = 0;
        int entDue = 0;
        List<SectorDiag> topSectors = new ArrayList<>(6);

        for (Map.Entry<String, WorldBudgetState> e : WORLDS.entrySet()) {
            WorldBudgetState world = e.getValue();
            for (int d = 0; d < DOMAIN_COUNT; d++) {
                DomainBudgetState ds = world.domains[d];
                String domTag = d == DOMAIN_ENTITY ? "ENT" : "BE";
                synchronized (ds) {
                    if (ds.everSliced || ds.lastTickSlicingActive || ds.slicingLatched) {
                        anySliced = true;
                    }
                    totalSectors += ds.sectors.size();
                    if (d == DOMAIN_BLOCK_ENTITY) {
                        beOverloaded += ds.lastTickOverloadedSectors;
                        beAdmitted += ds.lastTickAdmittedIslands;
                        beDue += ds.lastTickDueIslands;
                    } else {
                        entOverloaded += ds.lastTickOverloadedSectors;
                        entAdmitted += ds.lastTickAdmittedIslands;
                        entDue += ds.lastTickDueIslands;
                    }
                    var sit = ds.sectors.values().iterator();
                    while (sit.hasNext()) {
                        SectorBucket b = sit.next();
                        if (b.lastSumCpuNanos > 0L) {
                            topSectors.add(new SectorDiag(world.worldId, domTag, b.sectorKey,
                                b.lastSumCpuNanos, b.ewmaAdmittedRatio, b.lastTickSliced, b.topLabel));
                        }
                    }
                }
            }
        }

        int overloaded = beOverloaded + entOverloaded;
        String mode = !active ? "DISABLED" : (anySliced ? "SAFE_SLICING" : "FULL_PASSTHROUGH");
        String emptyPct = totalEval > 0L
            ? String.format("%.1f%%", (emptySkipped * 100.0d) / totalEval) : "0.0%";
        lines.add(TAG + "§7RegionBudget: §fmode=" + mode
            + " §7| tickEwma=§f" + String.format("%.1fms", tickEwma / 1_000_000.0d)
            + " §7| sectors=§f" + totalSectors + " §7(overloaded=§f" + overloaded + "§7)"
            + " | [BE] §f" + beAdmitted + "/" + beDue + "§7(ov=§f" + beOverloaded + "§7)"
            + " [ENT] §f" + entAdmitted + "/" + entDue + "§7(ov=§f" + entOverloaded + "§7)"
            + " | skipped=§f" + skipped + " §7(offenders=§f" + offenderSkips + "§7)"
            + " | workerEmptySkip=§f" + emptyPct);

        if (!topSectors.isEmpty()) {
            topSectors.sort((a, b) -> Long.compare(b.sumCpuNanos, a.sumCpuNanos));
            int limit = Math.min(3, topSectors.size());
            for (int i = 0; i < limit; i++) {
                SectorDiag d = topSectors.get(i);
                int scx = ChunkPos.getX(d.sectorKey) << 3;
                int scz = ChunkPos.getZ(d.sectorKey) << 3;
                double effTps = Math.max(0.0d, Math.min(20.0d, 20.0d * d.admittedRatio));
                lines.add(TAG + "  §8- §7[" + d.domainTag + "] §f" + d.worldId
                    + " §7chunk[" + scx + ".." + (scx + 7) + "," + scz + ".." + (scz + 7) + "]"
                    + " sumCpu=§f" + String.format("%.1fms", d.sumCpuNanos / 1_000_000.0d)
                    + " §7effTPS=§f" + String.format("%.1f", effTps)
                    + (d.sliced ? " §e[SLICED]" : " §a[FULL]")
                    + (d.label.isEmpty() ? "" : " §7(" + d.label + ")"));
            }
        }
        return lines;
    }

    private record HeavySectorPlan(SectorBucket bucket, IntArrayList idxs, long sumCpu) {
    }

    private record SectorDiag(String worldId, String domainTag, long sectorKey, long sumCpuNanos,
                              double admittedRatio, boolean sliced, String label) {
    }

    private static final class SectorBucket {
        final long sectorKey;
        long ewmaTotalCpuNanos;
        long lastSumCpuNanos;
        long lastMaxIslandNanos;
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

    private static final class IslandCostEntry {
        final long fingerprint;
        long ewmaNanos;
        long lastSeenTick;

        IslandCostEntry(long fingerprint) {
            this.fingerprint = fingerprint;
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

        OffenderEntry(long fingerprint, long anchorChunk, String label) {
            this.fingerprint = fingerprint;
            this.anchorChunk = anchorChunk;
            this.label = label == null ? "" : label;
        }
    }

    private static final class DomainBudgetState {
        final Long2ObjectOpenHashMap<SectorBucket> sectors = new Long2ObjectOpenHashMap<>(32);
        final Long2ObjectOpenHashMap<OffenderEntry> offenders = new Long2ObjectOpenHashMap<>(16);
        final Long2ObjectOpenHashMap<IslandCostEntry> fingerprintEwma = new Long2ObjectOpenHashMap<>(64);
        long waveWallEwmaNanos;
        boolean slicingLatched;
        long latchHoldUntilTick = Long.MIN_VALUE;
        long lastDecisionTick = Long.MIN_VALUE;
        int lastTickDueIslands;
        int lastTickAdmittedIslands;
        int lastTickOverloadedSectors;
        boolean lastTickSlicingActive;
        boolean everSliced;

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
            if (fingerprintEwma.size() > STALE_EVICT_SIZE_THRESHOLD) {
                var it = fingerprintEwma.long2ObjectEntrySet().fastIterator();
                while (it.hasNext()) {
                    var e = it.next();
                    if (currentTick - e.getValue().lastSeenTick > STALE_EVICT_AGE_TICKS) {
                        it.remove();
                    }
                }
                if (fingerprintEwma.size() > MAX_ENTRIES_HARD_CAP) {
                    evictOldestFingerprints(fingerprintEwma.size() - (MAX_ENTRIES_HARD_CAP >>> 1));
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

        private void evictOldestFingerprints(int toRemove) {
            if (toRemove <= 0 || fingerprintEwma.isEmpty()) {
                return;
            }
            IslandCostEntry[] all = fingerprintEwma.values().toArray(new IslandCostEntry[0]);
            Arrays.sort(all, (a, b) -> Long.compare(a.lastSeenTick, b.lastSeenTick));
            int limit = Math.min(toRemove, all.length);
            for (int i = 0; i < limit; i++) {
                fingerprintEwma.remove(all[i].fingerprint);
            }
        }
    }

    private static final class WorldBudgetState {
        final String worldId;
        final DomainBudgetState[] domains = { new DomainBudgetState(), new DomainBudgetState() };

        WorldBudgetState(String worldId) {
            this.worldId = worldId;
        }
    }
}
