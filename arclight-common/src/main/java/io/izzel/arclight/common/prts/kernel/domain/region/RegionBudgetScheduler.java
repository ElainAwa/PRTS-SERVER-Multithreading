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
    public static final int DOMAIN_HOST_MAIN = 2;
    /** Dedicated budget sub-domain isolating BlockEntity L1_LANE waves from bounded waves. */
    public static final int DOMAIN_BLOCK_ENTITY_LANE = 3;
    /** Dedicated budget sub-domain isolating Entity L1_LANE waves from bounded waves. */
    public static final int DOMAIN_ENTITY_LANE = 4;
    private static final int DOMAIN_COUNT = 5;

    public static final String SLICING_ENABLED_PROPERTY = "arclight.prts.regionBudgetSlicing";
    public static final String SLICE_BUDGET_MS_PROPERTY = "arclight.prts.regionSliceBudgetMs";
    public static final String OFFENDER_MS_PROPERTY = "arclight.prts.regionOffenderMs";
    public static final String GLOBAL_TICK_TRIGGER_MS_PROPERTY = "arclight.prts.regionGlobalTickTriggerMs";

    static final long TARGET_TICK_NANOS = 42_000_000L;
    static final long DEFAULT_GLOBAL_TRIGGER_NANOS = 45_000_000L;
    static final double MIN_PRESSURE_SCALE = 0.35d;
    static final double IDLE_WORKER_DOMAIN_MIN_SCALE = 0.75d;
    static final long WALL_PRESSURE_TRIGGER_NANOS = 28_000_000L;
    static final long ENTITY_WALL_PRESSURE_TRIGGER_NANOS = 22_000_000L;
    static final long HOST_WALL_PRESSURE_TRIGGER_NANOS = 15_000_000L;
    static final long BE_EXIT_WALL_NANOS = 20_000_000L;
    static final long ENTITY_EXIT_WALL_NANOS = 15_000_000L;
    static final long HOST_EXIT_WALL_NANOS = 8_000_000L;
    static final long BE_HEALTHY_SECTOR_CPU_FLOOR_NANOS = 6_000_000L;
    static final long ENTITY_HEALTHY_SECTOR_CPU_FLOOR_NANOS = 5_000_000L;
    static final long HOST_HEALTHY_SECTOR_CPU_FLOOR_NANOS = 1_500_000L;
    static final long HOST_MAIN_TARGET_NANOS = 10_000_000L;
    static final long HEALTHY_SECTOR_MAX_ISLAND_NANOS = 10_000_000L;
    static final long MIN_HEAVY_SECTOR_BUDGET_NANOS = 2_000_000L;
    static final int MAX_SECTOR_CONSECUTIVE_SKIPS = 3;
    static final int VANILLA_ENTITY_OVERLOAD_MIN_MOBS = 48;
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

    /** Returns true when safe-point region budget slicing is explicitly enabled via system property
     * or {@code prts-config/kernel.yml} ({@code features.region-budget-slicing}, off by default). */
    public static boolean enabled() {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return false;
        }
        String raw = System.getProperty(SLICING_ENABLED_PROPERTY);
        if (raw != null && !raw.isBlank()) {
            return Boolean.parseBoolean(raw.trim());
        }
        return KernelSettings.regionBudgetSlicingFast();
    }

    private static boolean isExplicitlyDisabled() {
        String raw = System.getProperty(SLICING_ENABLED_PROPERTY);
        return raw != null && raw.equalsIgnoreCase("false");
    }

    static long sliceBudgetNanos() {
        int ms = parseClampedInt(SLICE_BUDGET_MS_PROPERTY, KernelSettings.regionBudgetSliceMs(), 6, 40);
        return ms * 1_000_000L;
    }

    static long offenderThresholdNanos() {
        int ms = parseClampedInt(OFFENDER_MS_PROPERTY, KernelSettings.regionBudgetOffenderMs(), 8, 50);
        return ms * 1_000_000L;
    }

    static long globalTickTriggerNanos() {
        int ms = parseClampedInt(GLOBAL_TICK_TRIGGER_MS_PROPERTY, KernelSettings.regionBudgetTriggerMs(), 25, 100);
        return ms * 1_000_000L;
    }

    static long globalTickExitNanos(long triggerNanos) {
        long band = Math.max(5_000_000L, (triggerNanos * 2L) / 9L);
        return Math.max(20_000_000L, triggerNanos - band);
    }

    private static long domainTargetWallNanos(int domainId) {
        int base = parentDomainOf(domainId);
        if (base == DOMAIN_HOST_MAIN) {
            return HOST_MAIN_TARGET_NANOS;
        }
        long slice = sliceBudgetNanos();
        return base == DOMAIN_ENTITY ? Math.max(6_000_000L, (slice * 3L) >>> 2) : slice;
    }

    static long effectiveTargetTickNanos(long globalTrigger) {
        return Math.max(20_000_000L, globalTrigger - 3_000_000L);
    }

    static long domainWallTriggerNanos(int domainId, long globalTrigger) {
        int base = parentDomainOf(domainId);
        long raw = base == DOMAIN_HOST_MAIN
            ? HOST_WALL_PRESSURE_TRIGGER_NANOS
            : (base == DOMAIN_ENTITY ? ENTITY_WALL_PRESSURE_TRIGGER_NANOS : WALL_PRESSURE_TRIGGER_NANOS);
        return globalTrigger > DEFAULT_GLOBAL_TRIGGER_NANOS
            ? (raw * globalTrigger) / DEFAULT_GLOBAL_TRIGGER_NANOS : raw;
    }

    static long domainExitWallNanos(int domainId, long globalTrigger) {
        int base = parentDomainOf(domainId);
        long raw = base == DOMAIN_HOST_MAIN
            ? HOST_EXIT_WALL_NANOS
            : (base == DOMAIN_ENTITY ? ENTITY_EXIT_WALL_NANOS : BE_EXIT_WALL_NANOS);
        return globalTrigger > DEFAULT_GLOBAL_TRIGGER_NANOS
            ? (raw * globalTrigger) / DEFAULT_GLOBAL_TRIGGER_NANOS : raw;
    }

    private static long healthySectorCpuFloorNanos(int domainId) {
        int base = parentDomainOf(domainId);
        if (base == DOMAIN_HOST_MAIN) {
            return HOST_HEALTHY_SECTOR_CPU_FLOOR_NANOS;
        }
        return base == DOMAIN_ENTITY ? ENTITY_HEALTHY_SECTOR_CPU_FLOOR_NANOS : BE_HEALTHY_SECTOR_CPU_FLOOR_NANOS;
    }

    private static int normalizeDomain(int domainId) {
        return switch (domainId) {
            case DOMAIN_ENTITY -> DOMAIN_ENTITY;
            case DOMAIN_HOST_MAIN -> DOMAIN_HOST_MAIN;
            case DOMAIN_BLOCK_ENTITY_LANE -> DOMAIN_BLOCK_ENTITY_LANE;
            case DOMAIN_ENTITY_LANE -> DOMAIN_ENTITY_LANE;
            default -> DOMAIN_BLOCK_ENTITY;
        };
    }

    private static int parentDomainOf(int domainId) {
        if (domainId == DOMAIN_BLOCK_ENTITY_LANE) {
            return DOMAIN_BLOCK_ENTITY;
        }
        if (domainId == DOMAIN_ENTITY_LANE) {
            return DOMAIN_ENTITY;
        }
        return normalizeDomain(domainId);
    }

    /** Maps a primary domain id to its isolated L1_LANE budgeting sub-domain. */
    public static int laneDomainOf(int domainId) {
        int base = parentDomainOf(domainId);
        return base == DOMAIN_ENTITY ? DOMAIN_ENTITY_LANE : DOMAIN_BLOCK_ENTITY_LANE;
    }

    private static DomainBudgetState costStateOf(WorldBudgetState world, int dom) {
        return world.domains[parentDomainOf(dom)];
    }

    private static double computePressureScale(long globalWall, long globalTrigger, int dom,
                                               long domainWaveWall, int effectiveWorkers) {
        long targetTick = effectiveTargetTickNanos(globalTrigger);
        double scale = globalWall > targetTick
            ? Math.max(MIN_PRESSURE_SCALE, Math.min(1.0d, (double) targetTick / (double) globalWall))
            : 1.0d;
        if (effectiveWorkers > 1 && dom != DOMAIN_HOST_MAIN
                && domainWaveWall > 0L && domainWaveWall <= domainExitWallNanos(dom, globalTrigger)) {
            scale = Math.max(scale, IDLE_WORKER_DOMAIN_MIN_SCALE);
        }
        return scale;
    }

    private static int parseClampedInt(String prop, int defVal, int min, int max) {
        int fallback = Math.max(min, Math.min(max, defVal));
        String raw = System.getProperty(prop);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(raw.trim())));
        } catch (NumberFormatException ignored) {
            return fallback;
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

    /** Returns true when slicing is currently latched for {@code (worldId, domainId)}. */
    public static boolean isSlicingLatched(String worldId, int domainId) {
        if (!enabled() || worldId == null) {
            return false;
        }
        if (GLOBAL_TICK_WALL_EWMA_NANOS.get() > globalTickTriggerNanos()) {
            return true;
        }
        WorldBudgetState world = WORLDS.get(worldId);
        return world != null && world.domains[normalizeDomain(domainId)].slicingLatched;
    }

    /** Fast host-thread check for whether global tick pressure warrants DOMAIN_HOST_MAIN budgeting. */
    public static boolean isGlobalPressureLatched(String worldId) {
        if (!enabled() || worldId == null) {
            return false;
        }
        if (GLOBAL_TICK_WALL_EWMA_NANOS.get() > globalTickTriggerNanos()) {
            return true;
        }
        WorldBudgetState world = WORLDS.get(worldId);
        return world != null && world.domains[DOMAIN_HOST_MAIN].slicingLatched;
    }

    /** Deterministic safe-point admission for non-exempt vanilla mobs in overloaded sectors. */
    public static boolean shouldAdmitVanillaEntityInOverloadedSector(
            String worldId, long tickSeq, long sectorKey, int sectorMobCount, int indexInSector) {
        return shouldAdmitVanillaEntityInOverloadedSectorInternal(
            worldId, tickSeq, sectorKey, sectorMobCount, indexInSector, false);
    }

    static boolean shouldAdmitVanillaEntityInOverloadedSectorInternal(
            String worldId, long tickSeq, long sectorKey, int sectorMobCount,
            int indexInSector, boolean bypassConfigGate) {
        if ((!bypassConfigGate && !enabled()) || sectorMobCount < VANILLA_ENTITY_OVERLOAD_MIN_MOBS) {
            return true;
        }
        if (GLOBAL_TICK_WALL_EWMA_NANOS.get() <= Math.max(50_000_000L, globalTickTriggerNanos())) {
            return true;
        }
        if (!bypassConfigGate && !isSlicingLatched(worldId, DOMAIN_ENTITY)) {
            return true;
        }
        int stride = Math.min(4, Math.max(2, sectorMobCount / 24));
        int phase = Math.floorMod((int) tickSeq + indexInSector + Long.hashCode(sectorKey), stride);
        if (phase == 0) {
            return true;
        }
        TOTAL_SKIPPED_ISLANDS.incrementAndGet();
        return false;
    }

    /** Evaluates safe-point sector admission for one non-exempt L0_MAIN host BE or entity. */
    public static boolean tryAdmitHostMainUnit(String worldId, long tickSeq,
                                               long sectorKey, String label) {
        return tryAdmitHostMainUnitInternal(worldId, tickSeq, sectorKey, label, false);
    }

    static boolean tryAdmitHostMainUnitInternal(String worldId, long tickSeq,
                                                long sectorKey, String label,
                                                boolean bypassConfigGate) {
        if ((!bypassConfigGate && !enabled()) || worldId == null) {
            return true;
        }
        long globalWall = GLOBAL_TICK_WALL_EWMA_NANOS.get();
        long globalTrigger = globalTickTriggerNanos();
        long globalExit = globalTickExitNanos(globalTrigger);
        long hostTrigger = domainWallTriggerNanos(DOMAIN_HOST_MAIN, globalTrigger);
        long hostExit = domainExitWallNanos(DOMAIN_HOST_MAIN, globalTrigger);
        WorldBudgetState world = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new);
        DomainBudgetState ds = world.domains[DOMAIN_HOST_MAIN];
        synchronized (ds) {
            double scale = computePressureScale(globalWall, globalTrigger, DOMAIN_HOST_MAIN, ds.waveWallEwmaNanos, 1);
            long hostCap = Math.max(3_000_000L, (long) (HOST_MAIN_TARGET_NANOS * scale));
            long healthyFloor = (long) (HOST_HEALTHY_SECTOR_CPU_FLOOR_NANOS * Math.max(0.50d, scale));
            if (ds.lastDecisionTick != tickSeq) {
                long healthyHostSum = 0L;
                var sit = ds.sectors.values().iterator();
                while (sit.hasNext()) {
                    SectorBucket sb = sit.next();
                    if (sb.lastTickCpuAccum > 0L) {
                        long prevSample = sb.lastTickCpuAccum;
                        sb.ewmaTotalCpuNanos = sb.ewmaTotalCpuNanos == 0L
                            ? prevSample : ((sb.ewmaTotalCpuNanos * 7L + prevSample) >>> 3);
                        sb.lastTickCpuAccum = 0L;
                    }
                    if (sb.lastSeenTick >= tickSeq - 4L) {
                        boolean sbOver = sb.ewmaTotalCpuNanos > healthyFloor && sb.ewmaTotalCpuNanos > hostCap;
                        if (!sbOver) {
                            healthyHostSum += sb.ewmaTotalCpuNanos;
                        }
                    }
                }
                ds.lastTickTotalHostCpuNanos = healthyHostSum;
                ds.currentTickTotalHostCpuNanos = 0L;
                ds.lastDecisionTick = tickSeq;
                ds.lastTickDueIslands = 0;
                ds.lastTickAdmittedIslands = 0;
                ds.lastTickOverloadedSectors = 0;
                ds.lastTickLightSlicedSectors = 0;
                ds.lastTickSlicingActive = false;
                ds.pruneStaleIfNeeded(tickSeq);
            }
            boolean trigger = globalWall > globalTrigger || ds.waveWallEwmaNanos > hostTrigger;
            if (trigger) {
                ds.slicingLatched = true;
                long holdUntil = tickSeq + LATCH_MIN_HOLD_TICKS;
                if (holdUntil > ds.latchHoldUntilTick) {
                    ds.latchHoldUntilTick = holdUntil;
                }
            } else if (ds.slicingLatched && tickSeq >= ds.latchHoldUntilTick
                    && globalWall <= globalExit && ds.waveWallEwmaNanos <= hostExit) {
                ds.slicingLatched = false;
            }
            ds.lastTickDueIslands++;
            if (!ds.slicingLatched) {
                ds.lastTickAdmittedIslands++;
                return true;
            }
            ds.lastPressureScale = scale;
            SectorBucket bucket = ds.sectors.get(sectorKey);
            if (bucket == null) {
                bucket = new SectorBucket(sectorKey);
                ds.sectors.put(sectorKey, bucket);
            }
            bucket.lastSeenTick = tickSeq;
            if (label != null && !label.isEmpty() && bucket.topLabel.isEmpty()) {
                bucket.topLabel = label;
            }
            if (bucket.lastDecisionTick != tickSeq) {
                if (bucket.lastTickCpuAccum > 0L) {
                    long prevSample = bucket.lastTickCpuAccum;
                    bucket.ewmaTotalCpuNanos = bucket.ewmaTotalCpuNanos == 0L
                        ? prevSample : ((bucket.ewmaTotalCpuNanos * 7L + prevSample) >>> 3);
                    bucket.lastTickCpuAccum = 0L;
                }
                bucket.lastDecisionTick = tickSeq;
                bucket.lastSumCpuNanos = bucket.ewmaTotalCpuNanos;
                boolean sectorOver = bucket.ewmaTotalCpuNanos > healthyFloor && bucket.ewmaTotalCpuNanos > hostCap;
                boolean globalHostOver = globalWall > Math.max(50_000_000L, globalTrigger)
                    && ds.lastTickTotalHostCpuNanos > hostCap;
                if (sectorOver) {
                    int stride = (int) Math.min(4L, Math.max(2L,
                        (bucket.ewmaTotalCpuNanos + hostCap - 1L) / hostCap));
                    boolean run = Math.floorMod((int) tickSeq + mixSectorPhase(sectorKey), stride) == 0;
                    bucket.lastTickHostAdmitted = run;
                    bucket.lastTickSliced = !run;
                    bucket.updateAdmittedRatio(run ? 1 : 0, 1);
                    ds.lastTickOverloadedSectors++;
                } else if (globalHostOver) {
                    int stride = (int) Math.min(3L, Math.max(2L,
                        (ds.lastTickTotalHostCpuNanos + hostCap - 1L) / hostCap));
                    boolean run = Math.floorMod((int) tickSeq + mixSectorPhase(sectorKey), stride) == 0;
                    bucket.lastTickHostAdmitted = run;
                    bucket.lastTickSliced = !run;
                    bucket.updateAdmittedRatio(run ? 1 : 0, 1);
                    if (!run) {
                        ds.lastTickLightSlicedSectors++;
                    }
                } else {
                    bucket.lastTickHostAdmitted = true;
                    bucket.lastTickSliced = false;
                    bucket.updateAdmittedRatio(1, 1);
                }
            }
            if (bucket.lastTickHostAdmitted) {
                ds.lastTickAdmittedIslands++;
                return true;
            }
            ds.lastTickSlicingActive = true;
            ds.everSliced = true;
            TOTAL_SKIPPED_ISLANDS.incrementAndGet();
            return false;
        }
    }

    private static int mixSectorPhase(long sectorKey) {
        long z = (sectorKey + 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return (int) (z ^ (z >>> 31));
    }

    /** Records measured host-thread execution time for a DOMAIN_HOST_MAIN sector unit. */
    public static void recordHostMainUnitElapsed(String worldId, long tickSeq, long sectorKey,
                                                 String label, long elapsedNanos) {
        if (worldId == null || elapsedNanos <= 0L || isExplicitlyDisabled()) {
            return;
        }
        WorldBudgetState world = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new);
        DomainBudgetState ds = world.domains[DOMAIN_HOST_MAIN];
        synchronized (ds) {
            ds.currentTickTotalHostCpuNanos += elapsedNanos;
            SectorBucket bucket = ds.sectors.get(sectorKey);
            if (bucket == null) {
                if (ds.sectors.size() >= MAX_ENTRIES_HARD_CAP) {
                    return;
                }
                bucket = new SectorBucket(sectorKey);
                ds.sectors.put(sectorKey, bucket);
            }
            bucket.lastSeenTick = tickSeq;
            if (label != null && !label.isEmpty()) {
                bucket.topLabel = label;
            }
            if (bucket.lastElapsedTick != tickSeq) {
                if (bucket.lastTickCpuAccum > 0L) {
                    long prevSample = bucket.lastTickCpuAccum;
                    bucket.ewmaTotalCpuNanos = bucket.ewmaTotalCpuNanos == 0L
                        ? prevSample : ((bucket.ewmaTotalCpuNanos * 7L + prevSample) >>> 3);
                }
                bucket.lastElapsedTick = tickSeq;
                bucket.lastTickCpuAccum = elapsedNanos;
            } else {
                bucket.lastTickCpuAccum += elapsedNanos;
            }
            if (bucket.ewmaTotalCpuNanos == 0L) {
                bucket.ewmaTotalCpuNanos = bucket.lastTickCpuAccum;
            }
            bucket.lastSumCpuNanos = Math.max(bucket.ewmaTotalCpuNanos, bucket.lastTickCpuAccum);
        }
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
        DomainBudgetState costState = costStateOf(world, dom);
        int effectiveWorkers = Math.max(1, workerCount);
        long baseOffenderThreshold = offenderThresholdNanos();
        long globalWall = GLOBAL_TICK_WALL_EWMA_NANOS.get();
        long globalTrigger = globalTickTriggerNanos();
        long globalExit = globalTickExitNanos(globalTrigger);
        long domainTrigger = domainWallTriggerNanos(dom, globalTrigger);
        long domainExit = domainExitWallNanos(dom, globalTrigger);
        long baseHealthyFloor = healthySectorCpuFloorNanos(dom);
        long baseDomainTarget = domainTargetWallNanos(dom);

        synchronized (ds) {
            boolean freshTick = ds.lastDecisionTick != tickSeq;
            if (!freshTick && ds.lastDecisionIslandCount == islandCount) {
                return ds.lastDecisionMask != null ? ds.lastDecisionMask.clone() : null;
            }
            if (freshTick) {
                ds.lastDecisionTick = tickSeq;
                ds.lastTickDueIslands = islandCount;
                ds.lastTickAdmittedIslands = islandCount;
                ds.lastTickOverloadedSectors = 0;
                ds.lastTickLightSlicedSectors = 0;
                ds.lastTickSlicingActive = false;
            }

            long domainWaveWall;
            boolean anyCooledOffender = false;
            boolean[] cooledMask = null;
            synchronized (costState) {
                domainWaveWall = costState.waveWallEwmaNanos;
                if (costState.lastOffenderCoolTick != tickSeq) {
                    costState.lastOffenderCoolTick = tickSeq;
                    long coolStep = costState.slicingLatched
                        ? costState.activeOffenderThresholdNanos : baseOffenderThreshold;
                    var oit = costState.offenders.values().iterator();
                    while (oit.hasNext()) {
                        OffenderEntry entry = oit.next();
                        if (entry.debtNanos > 0L) {
                            entry.cooledTick = tickSeq;
                            entry.debtNanos = Math.max(0L, entry.debtNanos - coolStep);
                        }
                    }
                }
                if (!costState.offenders.isEmpty()) {
                    for (int i = 0; i < islandCount; i++) {
                        OffenderEntry entry = costState.offenders.get(fingerprints[i]);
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
            }

            boolean triggerPressure = globalWall > globalTrigger || domainWaveWall > domainTrigger;
            if (triggerPressure) {
                ds.slicingLatched = true;
                long holdUntil = tickSeq + LATCH_MIN_HOLD_TICKS;
                if (holdUntil > ds.latchHoldUntilTick) {
                    ds.latchHoldUntilTick = holdUntil;
                }
            }

            if (!ds.slicingLatched) {
                ds.lastPressureScale = 1.0d;
                ds.activeOffenderThresholdNanos = baseOffenderThreshold;
                return finishNonSliced(ds, freshTick, tickSeq, islandCount, anyCooledOffender, cooledMask);
            }

            long[] estNanos = new long[islandCount];
            long totalDueCpu = 0L;
            long maxDueIsland = 0L;
            for (int i = 0; i < islandCount; i++) {
                long est = estimateIslandNanos(costState, islandEwmaNanos, fingerprints, i, tickSeq);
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
                    ds.lastPressureScale = 1.0d;
                    ds.activeOffenderThresholdNanos = baseOffenderThreshold;
                    return finishNonSliced(ds, freshTick, tickSeq, islandCount, anyCooledOffender, cooledMask);
                }
            }

            double pressureScale = computePressureScale(globalWall, globalTrigger, dom, domainWaveWall, effectiveWorkers);
            ds.lastPressureScale = pressureScale;
            long effectiveDomainTarget = Math.max(4_000_000L, (long) (baseDomainTarget * pressureScale));
            long effectiveHealthyFloor = (long) (baseHealthyFloor * Math.max(0.50d, pressureScale));
            ds.activeOffenderThresholdNanos = Math.max(4_000_000L, (long) (baseOffenderThreshold * pressureScale));
            boolean idleWorkerDomain = effectiveWorkers > 1 && dom != DOMAIN_HOST_MAIN
                && domainWaveWall > 0L && domainWaveWall <= domainExit;
            int budgetWorkers = idleWorkerDomain
                ? effectiveWorkers : Math.max(1, Math.min(effectiveWorkers, 4));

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
            int lightSlicedSectors = 0;
            long healthyCpuDemand = 0L;
            long healthyCpuUsed = 0L;
            List<HeavySectorPlan> lightSectors = null;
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

                if (sumCpu <= effectiveHealthyFloor && maxIsland <= HEALTHY_SECTOR_MAX_ISLAND_NANOS) {
                    if (lightSectors == null) {
                        lightSectors = new ArrayList<>(16);
                    }
                    lightSectors.add(new HeavySectorPlan(bucket, idxs, sumCpu));
                    healthyCpuDemand += sumCpu;
                } else {
                    if (heavySectors == null) {
                        heavySectors = new ArrayList<>(8);
                    }
                    heavySectors.add(new HeavySectorPlan(bucket, idxs, sumCpu));
                }
            }

            if (lightSectors != null && !lightSectors.isEmpty()) {
                long workerCapacityCpu = baseDomainTarget * effectiveWorkers;
                boolean globalLightOverflow = globalWall > 50_000_000L
                    && (healthyCpuDemand > workerCapacityCpu || domainWaveWall > domainTrigger);
                if (!globalLightOverflow) {
                    for (int li = 0, ln = lightSectors.size(); li < ln; li++) {
                        HeavySectorPlan plan = lightSectors.get(li);
                        SectorBucket bucket = plan.bucket;
                        IntArrayList idxs = plan.idxs;
                        int sCount = idxs.size();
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
                        if (freshTick) {
                            bucket.consecutiveSectorSkips = 0;
                        }
                        bucket.updateAdmittedRatio(admittedHere, sCount);
                        bucket.lastTickSliced = admittedHere < sCount;
                    }
                } else {
                    int lCount = lightSectors.size();
                    if (lCount > 1) {
                        lightSectors.sort((a, b) -> Long.compare(a.bucket.sectorKey, b.bucket.sectorKey));
                    }
                    int maxLightSkips = globalWall > 80_000_000L ? 2 : 1;
                    long lightQuota = Math.max(effectiveDomainTarget, (workerCapacityCpu * 3L) >>> 2);
                    int startCursor = Math.floorMod(ds.globalLightRotationCursor, lCount);
                    int nextCursor = startCursor;
                    long lightAdmittedCpu = 0L;
                    for (int offset = 0; offset < lCount; offset++) {
                        int pos = (startCursor + offset) % lCount;
                        HeavySectorPlan plan = lightSectors.get(pos);
                        SectorBucket bucket = plan.bucket;
                        IntArrayList idxs = plan.idxs;
                        int sCount = idxs.size();
                        boolean mustAdmit = bucket.consecutiveSectorSkips >= maxLightSkips
                            || lightAdmittedCpu == 0L
                            || lightAdmittedCpu + plan.sumCpu <= lightQuota;
                        if (mustAdmit) {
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
                                    lightAdmittedCpu += estNanos[idx];
                                }
                            }
                            if (freshTick) {
                                bucket.consecutiveSectorSkips = 0;
                                nextCursor = (pos + 1) % lCount;
                            }
                            bucket.updateAdmittedRatio(admittedHere, sCount);
                            bucket.lastTickSliced = admittedHere < sCount;
                        } else {
                            totalSkipped += sCount;
                            lightSlicedSectors++;
                            if (freshTick) {
                                bucket.consecutiveSectorSkips++;
                            }
                            bucket.updateAdmittedRatio(0, sCount);
                            bucket.lastTickSliced = true;
                        }
                    }
                    healthyCpuUsed = lightAdmittedCpu;
                    if (freshTick) {
                        ds.globalLightRotationCursor = nextCursor;
                    }
                }
            }

            if (heavySectors != null && !heavySectors.isEmpty()) {
                int hCount = heavySectors.size();
                if (hCount > 1) {
                    heavySectors.sort((a, b) -> Long.compare(a.sumCpu, b.sumCpu));
                }
                long globalDomainCpuBudget = effectiveDomainTarget * budgetWorkers;
                long remainingCpuBudget = Math.max(effectiveDomainTarget, globalDomainCpuBudget - healthyCpuUsed);
                long singleSectorCap = effectiveDomainTarget;

                for (int h = 0; h < hCount; h++) {
                    HeavySectorPlan plan = heavySectors.get(h);
                    SectorBucket bucket = plan.bucket;
                    IntArrayList idxs = plan.idxs;
                    int sCount = idxs.size();
                    long fairShare = remainingCpuBudget / (hCount - h);
                    long sectorBudget = Math.max(MIN_HEAVY_SECTOR_BUDGET_NANOS,
                        Math.min(singleSectorCap, fairShare));

                    if (plan.sumCpu <= sectorBudget && bucket.crossTickDebtNanos < sectorBudget) {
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
                        if (freshTick) {
                            bucket.consecutiveSectorSkips = 0;
                        }
                        bucket.updateAdmittedRatio(admittedHere, sCount);
                        bucket.lastTickSliced = admittedHere < sCount;
                        continue;
                    }

                    overloadedSectors++;
                    boolean cooledWholeSector = bucket.lastSectorCooldownTick == tickSeq;
                    if (!cooledWholeSector && freshTick
                            && bucket.crossTickDebtNanos >= sectorBudget
                            && bucket.consecutiveSectorSkips < MAX_SECTOR_CONSECUTIVE_SKIPS) {
                        bucket.crossTickDebtNanos = Math.max(0L, bucket.crossTickDebtNanos - sectorBudget);
                        bucket.consecutiveSectorSkips++;
                        bucket.lastSectorCooldownTick = tickSeq;
                        cooledWholeSector = true;
                    }
                    if (cooledWholeSector) {
                        totalSkipped += sCount;
                        bucket.updateAdmittedRatio(0, sCount);
                        bucket.lastTickSliced = true;
                        continue;
                    }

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
                    if (freshTick) {
                        bucket.consecutiveSectorSkips = 0;
                        if (admittedHere > 0 && admittedHere < sCount) {
                            bucket.rotationCursor = nextCursor;
                        }
                        if (admittedHere == 1 && admittedCpu > sectorBudget) {
                            long maxDebt = sectorBudget * MAX_SECTOR_CONSECUTIVE_SKIPS;
                            bucket.crossTickDebtNanos = Math.min(maxDebt,
                                bucket.crossTickDebtNanos + (admittedCpu - sectorBudget));
                        }
                    }
                    bucket.updateAdmittedRatio(admittedHere, sCount);
                    bucket.lastTickSliced = skippedHere > 0;
                }
            }

            boolean[] result = totalSkipped > 0 ? activeMask : null;
            if (freshTick) {
                ds.lastTickDueIslands = islandCount;
                ds.lastTickAdmittedIslands = totalAdmitted;
                ds.lastTickOverloadedSectors = overloadedSectors;
                ds.lastTickLightSlicedSectors = lightSlicedSectors;
                ds.lastTickSlicingActive = totalSkipped > 0;
                ds.lastDecisionIslandCount = islandCount;
                ds.lastDecisionMask = result != null ? result.clone() : null;
                if (totalSkipped > 0) {
                    ds.everSliced = true;
                    TOTAL_SKIPPED_ISLANDS.addAndGet(totalSkipped);
                }
                if (offenderSkipped > 0) {
                    TOTAL_OFFENDER_COOLDOWNS.addAndGet(offenderSkipped);
                }
                ds.pruneStaleIfNeeded(tickSeq);
            }
            return result;
        }
    }

    private static boolean[] finishNonSliced(DomainBudgetState ds, boolean freshTick, long tickSeq,
                                             int islandCount, boolean anyCooledOffender,
                                             boolean[] cooledMask) {
        if (!anyCooledOffender) {
            if (freshTick) {
                ds.lastDecisionIslandCount = islandCount;
                ds.lastDecisionMask = null;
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
        boolean[] result = cooledSkipped > 0 ? activeMask : null;
        if (freshTick) {
            ds.lastTickAdmittedIslands = admitted;
            ds.lastTickSlicingActive = cooledSkipped > 0;
            ds.lastDecisionIslandCount = islandCount;
            ds.lastDecisionMask = result != null ? result.clone() : null;
            if (cooledSkipped > 0) {
                ds.everSliced = true;
                TOTAL_OFFENDER_COOLDOWNS.addAndGet(cooledSkipped);
                TOTAL_SKIPPED_ISLANDS.addAndGet(cooledSkipped);
            }
            ds.pruneStaleIfNeeded(tickSeq);
        }
        return result;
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
        if (cached != null) {
            long v = cached.ewmaNanos;
            if (v > 0L) {
                cached.lastSeenTick = tickSeq;
                return v;
            }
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
        WorldBudgetState world = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new);
        DomainBudgetState ds = costStateOf(world, normalizeDomain(domainId));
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

    /** Lock-free hot-path island cost recorder; acquires {@code synchronized (ds)} only for rare
     * slow-island offenders while capping {@code fingerprintEwma} at {@link #MAX_ENTRIES_HARD_CAP}. */
    public static void recordIslandActual(String worldId, int domainId, long tickSeq,
                                          long anchorChunk, long fingerprint, String debugLabel,
                                          long elapsedNanos) {
        if (worldId == null || elapsedNanos <= 0L || isExplicitlyDisabled()) {
            return;
        }
        int dom = parentDomainOf(domainId);
        WorldBudgetState world = WORLDS.computeIfAbsent(worldId, WorldBudgetState::new);
        DomainBudgetState ds = costStateOf(world, dom);
        long threshold = ds.slicingLatched ? ds.activeOffenderThresholdNanos : offenderThresholdNanos();
        boolean isOffender = elapsedNanos > threshold;

        IslandCostEntry cost = ds.fingerprintEwma.get(fingerprint);
        if (cost != null) {
            if (isOffender || dom != DOMAIN_BLOCK_ENTITY || (tickSeq & 7L) == 0L || cost.ewmaNanos == 0L) {
                long prev = cost.ewmaNanos;
                cost.ewmaNanos = prev == 0L ? elapsedNanos : ((prev * 3L + elapsedNanos) >>> 2);
                cost.lastSeenTick = tickSeq;
            }
        } else if (ds.fingerprintEwma.size() < MAX_ENTRIES_HARD_CAP) {
            IslandCostEntry created = ds.fingerprintEwma.computeIfAbsent(fingerprint, IslandCostEntry::new);
            long prev = created.ewmaNanos;
            created.ewmaNanos = prev == 0L ? elapsedNanos : ((prev * 3L + elapsedNanos) >>> 2);
            created.lastSeenTick = tickSeq;
        }

        if (!isOffender) {
            return;
        }

        long warnEwmaNanos;
        int warnStride;
        String warnLabel;
        synchronized (ds) {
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

    static int fingerprintCacheSizeForTest(String worldId, int domainId) {
        WorldBudgetState w = WORLDS.get(worldId);
        return w == null ? 0 : costStateOf(w, normalizeDomain(domainId)).fingerprintEwma.size();
    }

    /** Builds honest operator diagnostic lines for {@code /prts kernel modcompat}. */
    public static List<String> diagnosticLines() {
        List<String> lines = new ArrayList<>(6);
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
        int hostOverloaded = 0;
        int hostAdmitted = 0;
        int hostDue = 0;
        int totalLightSliced = 0;
        double minScale = 1.0d;
        List<SectorDiag> topSectors = new ArrayList<>(8);

        for (Map.Entry<String, WorldBudgetState> e : WORLDS.entrySet()) {
            WorldBudgetState world = e.getValue();
            for (int d = 0; d < DOMAIN_COUNT; d++) {
                DomainBudgetState ds = world.domains[d];
                int baseDom = parentDomainOf(d);
                String domTag = baseDom == DOMAIN_ENTITY ? "ENT" : (baseDom == DOMAIN_HOST_MAIN ? "HOST" : "BE");
                synchronized (ds) {
                    if (ds.everSliced || ds.lastTickSlicingActive || ds.slicingLatched) {
                        anySliced = true;
                    }
                    if (ds.lastPressureScale < minScale) {
                        minScale = ds.lastPressureScale;
                    }
                    totalSectors += ds.sectors.size();
                    totalLightSliced += ds.lastTickLightSlicedSectors;
                    if (baseDom == DOMAIN_BLOCK_ENTITY) {
                        beOverloaded += ds.lastTickOverloadedSectors;
                        beAdmitted += ds.lastTickAdmittedIslands;
                        beDue += ds.lastTickDueIslands;
                    } else if (baseDom == DOMAIN_ENTITY) {
                        entOverloaded += ds.lastTickOverloadedSectors;
                        entAdmitted += ds.lastTickAdmittedIslands;
                        entDue += ds.lastTickDueIslands;
                    } else {
                        hostOverloaded += ds.lastTickOverloadedSectors;
                        hostAdmitted += ds.lastTickAdmittedIslands;
                        hostDue += ds.lastTickDueIslands;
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

        int overloaded = beOverloaded + entOverloaded + hostOverloaded;
        String mode = !active ? "DISABLED" : (anySliced ? "SAFE_SLICING" : "FULL_PASSTHROUGH");
        String emptyPct = totalEval > 0L
            ? String.format("%.1f%%", (emptySkipped * 100.0d) / totalEval) : "0.0%";
        long cfgTriggerMs = globalTickTriggerNanos() / 1_000_000L;
        long cfgSliceMs = sliceBudgetNanos() / 1_000_000L;
        long cfgOffenderMs = offenderThresholdNanos() / 1_000_000L;
        lines.add(TAG + "§7RegionBudget: §fmode=" + mode
            + " §7| cfg=§f" + cfgTriggerMs + "/" + cfgSliceMs + "/" + cfgOffenderMs + "ms"
            + " §7| tickEwma=§f" + String.format("%.1fms", tickEwma / 1_000_000.0d)
            + " §7| scale=§f" + String.format("%.2f", minScale)
            + " §7| sectors=§f" + totalSectors + " §7(overloaded=§f" + overloaded + "§7"
            + (totalLightSliced > 0 ? ", lightSliced=§f" + totalLightSliced + "§7" : "") + ")"
            + " | [BE] §f" + beAdmitted + "/" + beDue + "§7(ov=§f" + beOverloaded + "§7)"
            + " [ENT] §f" + entAdmitted + "/" + entDue + "§7(ov=§f" + entOverloaded + "§7)"
            + " [HOST] §f" + hostAdmitted + "/" + hostDue + "§7(ov=§f" + hostOverloaded + "§7)"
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
        long crossTickDebtNanos;
        int consecutiveSectorSkips;
        long lastSectorCooldownTick = Long.MIN_VALUE;
        long lastDecisionTick = Long.MIN_VALUE;
        long lastElapsedTick = Long.MIN_VALUE;
        long lastTickCpuAccum;
        boolean lastTickHostAdmitted = true;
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
        volatile long ewmaNanos;
        volatile long lastSeenTick;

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
        final ConcurrentHashMap<Long, IslandCostEntry> fingerprintEwma = new ConcurrentHashMap<>(64);
        long waveWallEwmaNanos;
        volatile boolean slicingLatched;
        volatile long activeOffenderThresholdNanos = 15_000_000L;
        volatile double lastPressureScale = 1.0d;
        long latchHoldUntilTick = Long.MIN_VALUE;
        long lastDecisionTick = Long.MIN_VALUE;
        long lastOffenderCoolTick = Long.MIN_VALUE;
        boolean[] lastDecisionMask;
        int lastDecisionIslandCount = -1;
        int lastTickDueIslands;
        int lastTickAdmittedIslands;
        int lastTickOverloadedSectors;
        int lastTickLightSlicedSectors;
        int globalLightRotationCursor;
        long currentTickTotalHostCpuNanos;
        long lastTickTotalHostCpuNanos;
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
                var it = fingerprintEwma.entrySet().iterator();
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
        final DomainBudgetState[] domains = {
            new DomainBudgetState(), new DomainBudgetState(), new DomainBudgetState(),
            new DomainBudgetState(), new DomainBudgetState()
        };

        WorldBudgetState(String worldId) {
            this.worldId = worldId;
        }
    }
}
