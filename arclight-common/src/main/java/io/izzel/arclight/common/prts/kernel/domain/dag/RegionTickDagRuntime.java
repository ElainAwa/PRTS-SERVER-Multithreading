/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.dag;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.AdaptiveFootprintRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModLaneCoordinator;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyRuleRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionBudgetScheduler;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionTopology;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionTopologyWiring;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Region-level intra-tick DAG builder backed by {@link FlatDagScheduler}. Pre-launches disjoint
 * Tier-A mod BE islands concurrently with the entity wave, unlocks Tier-B islands and eligible
 * mod lanes via a held gate once parallel entities settle, and completes Tier-C/remaining lanes
 * through a single unified DAG await without intermediate wave barriers.
 */
public final class RegionTickDagRuntime {

    public static final String DAG_ENABLED_PROPERTY = "arclight.prts.regionTickDag";
    private static final int MAX_MACRO_REGIONS = 64;
    static final long MAX_COMPAT_ADDED_EPOCH_DELTA = 8L;

    static boolean withinAllowedEpochDelta(long currentEpoch, long baseEpoch) {
        return currentEpoch >= baseEpoch && (currentEpoch - baseEpoch) <= MAX_COMPAT_ADDED_EPOCH_DELTA;
    }

    private static final class StaticDagSkeleton {
        final ModTopologyWaveRuntime.PreparedWave boundedWave;
        final int boundedOrderEpoch;
        final ModTopologyWaveRuntime.PreparedWave laneWave;
        final int laneOrderEpoch;
        final int flatBoundedCount;
        final int[] nodeIsland;
        final int[] nodeShard;
        final int[] islandNodeBase;
        final int[] islandTailNode;
        final int[] islandNodeCounts;
        final String[] boundedFootprintKeys;
        final String[] laneFootprintKeys;
        final int[] staticEdgeFrom;
        final int[] staticEdgeTo;
        final int staticEdgeCount;

        StaticDagSkeleton(ModTopologyWaveRuntime.PreparedWave boundedWave, int boundedOrderEpoch,
                          ModTopologyWaveRuntime.PreparedWave laneWave, int laneOrderEpoch,
                          int flatBoundedCount, int[] nodeIsland, int[] nodeShard,
                          int[] islandNodeBase, int[] islandTailNode, int[] islandNodeCounts,
                          String[] boundedFootprintKeys, String[] laneFootprintKeys,
                          int[] staticEdgeFrom, int[] staticEdgeTo, int staticEdgeCount) {
            this.boundedWave = boundedWave;
            this.boundedOrderEpoch = boundedOrderEpoch;
            this.laneWave = laneWave;
            this.laneOrderEpoch = laneOrderEpoch;
            this.flatBoundedCount = flatBoundedCount;
            this.nodeIsland = nodeIsland;
            this.nodeShard = nodeShard;
            this.islandNodeBase = islandNodeBase;
            this.islandTailNode = islandTailNode;
            this.islandNodeCounts = islandNodeCounts;
            this.boundedFootprintKeys = boundedFootprintKeys;
            this.laneFootprintKeys = laneFootprintKeys;
            this.staticEdgeFrom = staticEdgeFrom;
            this.staticEdgeTo = staticEdgeTo;
            this.staticEdgeCount = staticEdgeCount;
        }

        boolean matches(ModTopologyWaveRuntime.PreparedWave b, ModTopologyWaveRuntime.PreparedWave l) {
            return this.boundedWave == b
                && this.boundedOrderEpoch == b.orderEpoch()
                && this.laneWave == l
                && this.laneOrderEpoch == (l != null ? l.orderEpoch() : 0);
        }
    }

    private static final class RegisteredBeWave {
        final Object cacheToken;
        final ModTopologyWaveRuntime.PreparedWave boundedWave;
        final ModTopologyWaveRuntime.PreparedWave laneWave;
        final LongOpenHashSet vanillaBeChunks;
        final LongSupplier epochSupplier;
        final long compatEpoch;
        final int ruleVer;
        final long circuitVer;
        final long adaptiveVer;
        final Runnable onBeforeLaunch;
        final LongSupplier onBeforeLaunchSeq;
        volatile StaticDagSkeleton cachedSkeleton;

        RegisteredBeWave(Object cacheToken,
                         ModTopologyWaveRuntime.PreparedWave boundedWave,
                         ModTopologyWaveRuntime.PreparedWave laneWave,
                         LongOpenHashSet vanillaBeChunks,
                         LongSupplier epochSupplier,
                         long compatEpoch,
                         int ruleVer,
                         long circuitVer,
                         long adaptiveVer,
                         Runnable onBeforeLaunch,
                         LongSupplier onBeforeLaunchSeq,
                         StaticDagSkeleton cachedSkeleton) {
            this.cacheToken = cacheToken;
            this.boundedWave = boundedWave;
            this.laneWave = laneWave;
            this.vanillaBeChunks = vanillaBeChunks;
            this.epochSupplier = epochSupplier;
            this.compatEpoch = compatEpoch;
            this.ruleVer = ruleVer;
            this.circuitVer = circuitVer;
            this.adaptiveVer = adaptiveVer;
            this.onBeforeLaunch = onBeforeLaunch;
            this.onBeforeLaunchSeq = onBeforeLaunchSeq;
            this.cachedSkeleton = cachedSkeleton;
        }

        boolean stillValid() {
            return isDagEligibleWave(boundedWave, laneWave)
                && withinAllowedEpochDelta(epochSupplier.getAsLong(), compatEpoch)
                && ModTopologyRuleRegistry.version() == ruleVer
                && ModCircuitBreaker.version() == circuitVer
                && AdaptiveFootprintRegistry.version() == adaptiveVer;
        }
    }

    private static boolean isDagEligibleWave(ModTopologyWaveRuntime.PreparedWave boundedWave,
                                             ModTopologyWaveRuntime.PreparedWave laneWave) {
        if (boundedWave == null || !boundedWave.allMutexFree()) {
            return false;
        }
        int count = boundedWave.islandCount();
        return count >= 2
            || (count == 1 && (boundedWave.hasChunkDagPlan(0)
                || (laneWave != null && laneWave.islandCount() >= 1)));
    }

    /** Live single-DAG handle for BE and lane islands pre-launched during one world tick. */
    public static final class PreLaunchedBeDag {
        private final String worldId;
        private final Object cacheToken;
        private final ModTopologyWaveRuntime.PreparedWave prepared;
        private final LongSupplier epochSupplier;
        private final long expectedEpoch;
        private final ModWaveScope[] scopes;
        private final ModTopologyWaveRuntime.SuperIsland[] islands;
        private final WorkerPool pool;
        private record DeferredLaneTask(int laneIdx, ModTopologyWaveRuntime.SuperIsland island,
                                        ModWaveScope scope, Runnable releaseBody) {
        }

        private final ModTopologyWaveRuntime.PreparedWave lanePrepared;
        private final ModTopologyWaveRuntime.SuperIsland[] laneIslands;
        private final ModWaveScope[] laneScopes;
        private final ConcurrentLinkedQueue<DeferredLaneTask> laneRejected;
        private final ModWaveScope[][] chunkChildScopes;
        private final AtomicLong[] chunkIslandCostAccum;
        private final AtomicInteger[] islandRemainingNodes;
        private final AtomicBoolean[] islandReclaimed;
        private final AtomicReferenceArray<ModWaveScope> nonEmptyBoundedScopes;
        private final AtomicBoolean anyNonEmptyBoundedScope;
        private final AtomicBoolean workerBoundedRefreshed;
        private final AtomicBoolean workerLaneRefreshed;
        private final AtomicBoolean anyLaneRejected;
        private final AtomicLong maxExecutedIslandNanos;
        private final boolean[] activeIslandMask;
        private final boolean[] laneActiveMask;
        private final long budgetTickSeq;
        private final int admittedBoundedUnits;
        private final int admittedLaneUnits;
        private final int[] nodeIsland;
        private final int[] nodeShard;
        private final int flatBoundedCount;
        private final AtomicBoolean[] flatNodeExecutedFlags;
        private final AtomicBoolean[] laneExecutedFlags;
        private final boolean[] laneRejectedFlags;
        private final int laneCount;
        private final int gateParEntities;
        private final int gateHostEntities;
        private final int gateVanillaBe;
        private final RegionTopology.MacroRegionSnapshot macroSnapshot;
        private final int macroRegionCount;
        private final int[] gateParByRegion;
        private final int[] gateHostByRegion;
        private final int[] gateVanillaByRegion;
        private final int[] allGateIds;
        private final FlatDagScheduler.Execution execution;
        private volatile boolean tierBLaunched;
        private volatile boolean hostEntitiesReleased;
        private volatile boolean vanillaGatesReleased;
        private volatile boolean laneWaveActive;
        private boolean consumed;

        PreLaunchedBeDag(String worldId, Object cacheToken,
                         ModTopologyWaveRuntime.PreparedWave prepared,
                         LongSupplier epochSupplier, long expectedEpoch,
                         ModWaveScope[] scopes, ModWaveScope[][] chunkChildScopes,
                         AtomicLong[] chunkIslandCostAccum,
                         int[] islandNodeCounts, boolean[] activeIslandMask,
                         boolean[] laneActiveMask, long budgetTickSeq,
                         int[] nodeIsland, int[] nodeShard, int flatBoundedCount,
                         WorkerPool pool,
                         ModTopologyWaveRuntime.PreparedWave lanePrepared,
                         ModWaveScope[] laneScopes,
                         FlatDagScheduler.Graph graph,
                         int gateParEntities, int gateHostEntities, int gateVanillaBe,
                         RegionTopology.MacroRegionSnapshot macroSnapshot,
                         int[] gateParByRegion, int[] gateHostByRegion, int[] gateVanillaByRegion,
                         int[] allGateIds) {
            this.worldId = worldId;
            this.cacheToken = cacheToken;
            this.prepared = prepared;
            this.epochSupplier = epochSupplier;
            this.expectedEpoch = expectedEpoch;
            this.scopes = scopes;
            this.chunkChildScopes = chunkChildScopes;
            this.chunkIslandCostAccum = chunkIslandCostAccum;
            this.islands = prepared.islands();
            int nIslands = this.islands.length;
            this.islandRemainingNodes = new AtomicInteger[nIslands];
            this.islandReclaimed = new AtomicBoolean[nIslands];
            for (int i = 0; i < nIslands; i++) {
                this.islandRemainingNodes[i] = new AtomicInteger(islandNodeCounts[i]);
                this.islandReclaimed[i] = new AtomicBoolean();
            }
            this.nonEmptyBoundedScopes = new AtomicReferenceArray<>(nIslands);
            this.anyNonEmptyBoundedScope = new AtomicBoolean();
            this.workerBoundedRefreshed = new AtomicBoolean();
            this.workerLaneRefreshed = new AtomicBoolean();
            this.anyLaneRejected = new AtomicBoolean();
            this.maxExecutedIslandNanos = new AtomicLong();
            this.activeIslandMask = activeIslandMask;
            this.laneActiveMask = laneActiveMask;
            this.budgetTickSeq = budgetTickSeq;
            this.admittedBoundedUnits = prepared.executedUnitCount(activeIslandMask);
            this.admittedLaneUnits = (lanePrepared != null && laneScopes != null)
                ? lanePrepared.executedUnitCount(laneActiveMask) : 0;
            this.nodeIsland = nodeIsland;
            this.nodeShard = nodeShard;
            this.flatBoundedCount = flatBoundedCount;
            this.pool = pool;
            this.flatNodeExecutedFlags = new AtomicBoolean[flatBoundedCount];
            for (int i = 0; i < flatBoundedCount; i++) {
                this.flatNodeExecutedFlags[i] = new AtomicBoolean();
            }
            this.lanePrepared = lanePrepared;
            if (lanePrepared != null && laneScopes != null) {
                this.laneIslands = lanePrepared.islands();
                this.laneScopes = laneScopes;
                this.laneCount = this.laneIslands.length;
                this.laneRejected = new ConcurrentLinkedQueue<>();
                this.laneExecutedFlags = new AtomicBoolean[this.laneCount];
                this.laneRejectedFlags = new boolean[this.laneCount];
                for (int i = 0; i < this.laneCount; i++) {
                    this.laneExecutedFlags[i] = new AtomicBoolean();
                }
                this.laneWaveActive = this.laneCount > 0;
            } else {
                this.laneIslands = null;
                this.laneScopes = null;
                this.laneCount = 0;
                this.laneRejected = null;
                this.laneExecutedFlags = null;
                this.laneRejectedFlags = null;
            }
            this.gateParEntities = gateParEntities;
            this.gateHostEntities = gateHostEntities;
            this.gateVanillaBe = gateVanillaBe;
            this.macroSnapshot = macroSnapshot;
            this.macroRegionCount = gateParByRegion != null ? gateParByRegion.length : 0;
            this.gateParByRegion = gateParByRegion;
            this.gateHostByRegion = gateHostByRegion;
            this.gateVanillaByRegion = gateVanillaByRegion;
            this.allGateIds = allGateIds;
            FlatDagScheduler.LaneGate laneGate = this.laneCount > 0 ? new FlatDagScheduler.LaneGate() {
                @Override
                public boolean isGatedNode(int nodeId) {
                    if (nodeId < flatBoundedCount || nodeId >= flatBoundedCount + laneCount) {
                        return false;
                    }
                    int li = nodeId - flatBoundedCount;
                    if (laneActiveMask != null && !laneActiveMask[li]) {
                        return false;
                    }
                    return laneIslands[li].processMutexKeys().length > 0;
                }

                @Override
                public boolean tryGate(WorkerPool targetPool, int nodeId, Runnable body) {
                    return gateLaneNode(targetPool, nodeId, body);
                }
            } : null;
            this.execution = FlatDagScheduler.launchAsync(
                pool,
                graph,
                this::runDagNode,
                laneGate,
                Math.max(1, pool.count()),
                allGateIds,
                this::reclaimWaveOnFinalWorker);
        }

        private void reclaimWaveOnFinalWorker() {
            prepared.refreshOrderExternal(worldId, ModDomain.Kind.BLOCK_ENTITY);
            workerBoundedRefreshed.set(true);
            if (laneWaveActive && lanePrepared != null && !anyLaneRejected.get()
                    && (laneRejected == null || laneRejected.isEmpty())) {
                lanePrepared.refreshOrderExternal(worldId, ModDomain.Kind.BLOCK_ENTITY);
                workerLaneRefreshed.set(true);
            }
        }

        private boolean gateLaneNode(WorkerPool targetPool, int nodeId, Runnable body) {
            if (nodeId < flatBoundedCount || nodeId >= flatBoundedCount + laneCount) {
                return false;
            }
            int laneIdx = nodeId - flatBoundedCount;
            if (laneActiveMask != null && !laneActiveMask[laneIdx]) {
                return false;
            }
            String[] mutexes = laneIslands[laneIdx].processMutexKeys();
            if (mutexes.length == 0) {
                return false;
            }
            boolean accepted = ModLaneCoordinator.submitExclusive(targetPool, mutexes, body, null);
            if (!accepted) {
                // Hold DAG successors until the host runs this rejected lane island with its scope.
                laneRejectedFlags[laneIdx] = true;
                anyLaneRejected.set(true);
                laneRejected.add(new DeferredLaneTask(laneIdx, laneIslands[laneIdx], laneScopes[laneIdx], body));
            }
            return true;
        }

        private boolean tryDrainOneDeferredLane(boolean executeIsland) {
            if (laneRejected == null) {
                return false;
            }
            DeferredLaneTask task = laneRejected.poll();
            if (task == null) {
                return false;
            }
            if (executeIsland) {
                long t0 = System.nanoTime();
                try {
                    ModTopologyWaveRuntime.executeIslandOnCurrentThread(worldId, task.island(), task.scope());
                    task.scope().flushOnHost();
                } finally {
                    lanePrepared.recordIslandCostExternal(task.laneIdx(), System.nanoTime() - t0);
                }
            }
            task.releaseBody().run();
            return true;
        }

        private void runDagNode(int nodeId) {
            if (nodeId < flatBoundedCount) {
                int islandIdx = nodeIsland[nodeId];
                if (activeIslandMask != null && !activeIslandMask[islandIdx]) {
                    if (islandRemainingNodes[islandIdx].decrementAndGet() == 0) {
                        islandReclaimed[islandIdx].set(true);
                    }
                    return;
                }
                flatNodeExecutedFlags[nodeId].set(true);
                int shard = nodeShard[nodeId];
                long t0 = System.nanoTime();
                try {
                    if (shard == -1) {
                        ModTopologyWaveRuntime.executeIslandOnCurrentThread(
                            worldId, islands[islandIdx], scopes[islandIdx]);
                    } else if (shard >= 0) {
                        ModTopologyWaveRuntime.executeChunkDagShardOnCurrentThread(
                            worldId, prepared, islandIdx, shard, chunkChildScopes[islandIdx][shard]);
                    } else {
                        ModTopologyWaveRuntime.executeChunkDagTailOnCurrentThread(
                            worldId, prepared, islandIdx, scopes[islandIdx]);
                    }
                } finally {
                    long elapsed = System.nanoTime() - t0;
                    if (shard >= 0) {
                        prepared.recordShardCostExternal(islandIdx, shard, elapsed);
                    }
                    AtomicLong acc = chunkIslandCostAccum != null ? chunkIslandCostAccum[islandIdx] : null;
                    if (acc != null) {
                        acc.addAndGet(elapsed);
                    } else {
                        prepared.recordIslandCostExternal(islandIdx, elapsed);
                    }
                    if (islandRemainingNodes[islandIdx].decrementAndGet() == 0) {
                        long islandTotal = acc != null ? acc.get() : elapsed;
                        if (acc != null && islandTotal > 0L) {
                            prepared.recordIslandCostExternal(islandIdx, islandTotal);
                        }
                        if (islandTotal > 0L) {
                            updateMaxLong(maxExecutedIslandNanos, islandTotal);
                            if (RegionBudgetScheduler.enabled()) {
                                ModTopologyWaveRuntime.SuperIsland isl = islands[islandIdx];
                                RegionBudgetScheduler.recordIslandActual(worldId,
                                    RegionBudgetScheduler.DOMAIN_BLOCK_ENTITY, budgetTickSeq,
                                    isl.anchorChunk(), isl.budgetFingerprint(), isl.budgetLabel(), islandTotal);
                            }
                        }
                        reclaimIslandOnWorker(islandIdx);
                    }
                }
                return;
            }
            int laneIdx = nodeId - flatBoundedCount;
            if (laneIdx < laneCount && !laneRejectedFlags[laneIdx]) {
                if (laneActiveMask != null && !laneActiveMask[laneIdx]) {
                    return;
                }
                laneExecutedFlags[laneIdx].set(true);
                long t0 = System.nanoTime();
                try {
                    ModTopologyWaveRuntime.executeIslandOnCurrentThread(
                        worldId, laneIslands[laneIdx], laneScopes[laneIdx]);
                } finally {
                    long laneElapsed = System.nanoTime() - t0;
                    lanePrepared.recordIslandCostExternal(laneIdx, laneElapsed);
                    if (laneElapsed > 0L) {
                        updateMaxLong(maxExecutedIslandNanos, laneElapsed);
                        if (RegionBudgetScheduler.enabled()) {
                            ModTopologyWaveRuntime.SuperIsland isl = laneIslands[laneIdx];
                            RegionBudgetScheduler.recordIslandActual(worldId,
                                RegionBudgetScheduler.DOMAIN_BLOCK_ENTITY, budgetTickSeq,
                                isl.anchorChunk(), isl.budgetFingerprint(), isl.budgetLabel(), laneElapsed);
                        }
                    }
                }
            }
        }

        private void reclaimIslandOnWorker(int islandIdx) {
            if (!islandReclaimed[islandIdx].compareAndSet(false, true)) {
                return;
            }
            if (chunkChildScopes != null) {
                ModWaveScope[] children = chunkChildScopes[islandIdx];
                if (children != null) {
                    ModWaveScope parent = scopes[islandIdx];
                    for (int s = 0; s < children.length; s++) {
                        parent.mergeSubShard(children[s]);
                    }
                }
            }
            if (scopes[islandIdx].hasPendingHostFlush()) {
                nonEmptyBoundedScopes.set(islandIdx, scopes[islandIdx]);
                anyNonEmptyBoundedScope.set(true);
            }
        }

        private static void updateMaxLong(AtomicLong target, long candidate) {
            long prev;
            while (candidate > (prev = target.get())) {
                if (target.compareAndSet(prev, candidate)) {
                    return;
                }
            }
        }

        public int executedBoundedUnits() {
            return admittedBoundedUnits;
        }

        public int executedLaneUnits() {
            return admittedLaneUnits;
        }

        public boolean workerBoundedRefreshed() {
            return workerBoundedRefreshed.get();
        }

        public boolean laneWaveExecuted() {
            return laneWaveActive;
        }

        /** Returns the exact {@link RegionTopology.MacroRegionSnapshot} used to build per-region gates, or null. */
        public RegionTopology.MacroRegionSnapshot macroRegionSnapshot() {
            return macroSnapshot;
        }

        /** Number of active per-macro-region gate slots (0 when global-only fallback is active). */
        public int macroRegionGateCount() {
            return macroRegionCount;
        }

        /** Releases the parallel-entity gate for a single macro-region {@code regionId} (idempotent). */
        public void releaseMacroRegionParGate(int regionId) {
            if (gateParByRegion == null || regionId < 0 || regionId >= macroRegionCount) {
                return;
            }
            if (!withinAllowedEpochDelta(epochSupplier.getAsLong(), expectedEpoch) || !pool.accepting()) {
                return;
            }
            execution.releaseGate(gateParByRegion[regionId]);
        }

        /** Releases the host-serial-entity gate for a single macro-region {@code regionId} (idempotent). */
        public void releaseMacroRegionHostGate(int regionId) {
            if (gateHostByRegion == null || regionId < 0 || regionId >= macroRegionCount) {
                return;
            }
            if (!withinAllowedEpochDelta(epochSupplier.getAsLong(), expectedEpoch) || !pool.accepting()) {
                return;
            }
            execution.releaseGate(gateHostByRegion[regionId]);
        }

        /** Releases the vanilla-BE gate for a single macro-region {@code regionId} (idempotent). */
        public void releaseMacroRegionVanillaGate(int regionId) {
            if (gateVanillaByRegion == null || regionId < 0 || regionId >= macroRegionCount) {
                return;
            }
            if (!withinAllowedEpochDelta(epochSupplier.getAsLong(), expectedEpoch) || !pool.accepting()) {
                return;
            }
            execution.releaseGate(gateVanillaByRegion[regionId]);
        }

        /** Releases the global and all per-macro-region vanilla-BE gates once vanilla BEs finish. */
        public void releaseAllVanillaGates() {
            if (vanillaGatesReleased) {
                return;
            }
            vanillaGatesReleased = true;
            if (!withinAllowedEpochDelta(epochSupplier.getAsLong(), expectedEpoch) || !pool.accepting()) {
                return;
            }
            execution.releaseGate(gateVanillaBe);
            if (gateVanillaByRegion != null) {
                for (int r = 0; r < macroRegionCount; r++) {
                    execution.releaseGate(gateVanillaByRegion[r]);
                }
            }
        }

        /** Releases Tier-B BE islands and parallel-entity-blocked lanes once parallel entities complete. */
        public void releaseTierBAfterParallelEntities() {
            if (tierBLaunched) {
                return;
            }
            tierBLaunched = true;
            if (!withinAllowedEpochDelta(epochSupplier.getAsLong(), expectedEpoch) || !pool.accepting()) {
                return;
            }
            execution.releaseGate(gateParEntities);
            if (gateParByRegion != null) {
                for (int r = 0; r < macroRegionCount; r++) {
                    execution.releaseGate(gateParByRegion[r]);
                }
            }
        }

        /** Releases BE shards/islands blocked only by host-serial entities once entity ticking finishes. */
        public void releaseHostEntitiesGate() {
            if (hostEntitiesReleased) {
                return;
            }
            hostEntitiesReleased = true;
            if (!withinAllowedEpochDelta(epochSupplier.getAsLong(), expectedEpoch) || !pool.accepting()) {
                return;
            }
            execution.releaseGate(gateParEntities);
            execution.releaseGate(gateHostEntities);
            if (gateParByRegion != null) {
                for (int r = 0; r < macroRegionCount; r++) {
                    execution.releaseGate(gateParByRegion[r]);
                    execution.releaseGate(gateHostByRegion[r]);
                }
            }
        }

        /** Steals one ready BE island or chunk-DAG shard on the host thread. */
        public boolean tryStealTailOnHost() {
            return execution.tryStealOne() || tryDrainOneDeferredLane(true);
        }

        public Object cacheToken() {
            return cacheToken;
        }

        public boolean matchesToken(Object token) {
            return token != null && token == this.cacheToken;
        }

        /** Opens remaining gates, overlaps host work, awaits the single DAG, and flushes all
         * non-empty ModWaveScopes deterministically on the host thread. */
        public void finishRemainingOnHost(ServerLevel level, Runnable hostOverlapWork) {
            if (consumed) {
                return;
            }
            consumed = true;
            long finishStart = System.nanoTime();
            for (int i = 0; i < allGateIds.length; i++) {
                execution.releaseGate(allGateIds[i]);
            }
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            execution.await(false, true, () -> {
                ModTopologyWaveRuntime.pumpCooperativeHostOnce();
                return tryDrainOneDeferredLane(true);
            });
            long activeWall = Math.max(System.nanoTime() - finishStart, maxExecutedIslandNanos.get());
            RegionBudgetScheduler.recordWaveWallClock(worldId, RegionBudgetScheduler.DOMAIN_BLOCK_ENTITY, activeWall);
            reclaimUnclaimedIslandsOnHost(true);
            if (laneWaveActive && !workerLaneRefreshed.get()) {
                lanePrepared.refreshOrderExternal(worldId, ModDomain.Kind.BLOCK_ENTITY);
            }
            if (!workerBoundedRefreshed.get()) {
                prepared.refreshOrderExternal(worldId, ModDomain.Kind.BLOCK_ENTITY);
            }
            flushAllScopes();
        }

        private void reclaimUnclaimedIslandsOnHost(boolean recordCosts) {
            int n = scopes.length;
            for (int i = 0; i < n; i++) {
                if (!islandReclaimed[i].compareAndSet(false, true)) {
                    continue;
                }
                if (recordCosts && chunkIslandCostAccum != null) {
                    AtomicLong acc = chunkIslandCostAccum[i];
                    if (acc != null) {
                        long elapsed = acc.get();
                        if (elapsed > 0L) {
                            prepared.recordIslandCostExternal(i, elapsed);
                        }
                    }
                }
                if (chunkChildScopes != null) {
                    ModWaveScope[] children = chunkChildScopes[i];
                    if (children != null) {
                        ModWaveScope parent = scopes[i];
                        for (int s = 0; s < children.length; s++) {
                            parent.mergeSubShard(children[s]);
                        }
                    }
                }
                if (scopes[i].hasPendingHostFlush()) {
                    nonEmptyBoundedScopes.set(i, scopes[i]);
                    anyNonEmptyBoundedScope.set(true);
                }
            }
        }

        boolean hadAnyExecutedWork() {
            for (int i = 0; i < flatNodeExecutedFlags.length; i++) {
                if (flatNodeExecutedFlags[i].get()) {
                    return true;
                }
            }
            if (laneExecutedFlags != null) {
                for (int i = 0; i < laneExecutedFlags.length; i++) {
                    if (laneExecutedFlags[i].get()) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** Cancels unstarted gated nodes and drains already-launched islands on cache mismatch,
         * merging any partially executed chunk sub-shards before flushing non-empty scopes. */
        public void drainLaunchedOnlyOnHost() {
            if (consumed) {
                return;
            }
            consumed = true;
            execution.cancelUnstartedAndReleaseGates(allGateIds);
            execution.await(false, false, () -> tryDrainOneDeferredLane(false));
            laneWaveActive = false;
            reclaimUnclaimedIslandsOnHost(false);
            flushAllScopes();
        }

        private void flushAllScopes() {
            int n = scopes.length;
            boolean hasBounded = anyNonEmptyBoundedScope.get();
            int nonEmptyBounded = 0;
            int comparatorIslands = 0;
            if (hasBounded) {
                for (int i = 0; i < n; i++) {
                    ModWaveScope s = nonEmptyBoundedScopes.get(i);
                    if (s != null) {
                        nonEmptyBounded++;
                        if (s.hasDeferredComparators()) {
                            comparatorIslands++;
                        }
                    }
                }
            }
            RegionBudgetScheduler.recordWorkerReclaimScopes(n - nonEmptyBounded, n);
            boolean hasLane = false;
            if (laneScopes != null) {
                for (int i = 0; i < laneScopes.length; i++) {
                    if (laneScopes[i].hasPendingHostFlush()) {
                        hasLane = true;
                        if (laneScopes[i].hasDeferredComparators()) {
                            comparatorIslands++;
                        }
                    }
                }
            }
            if (!hasBounded && !hasLane) {
                return;
            }
            LongOpenHashSet dedupe = comparatorIslands > 1 ? new LongOpenHashSet(16) : null;
            if (hasBounded) {
                for (int i = 0; i < n; i++) {
                    ModWaveScope s = nonEmptyBoundedScopes.get(i);
                    if (s != null) {
                        s.flushOnHost(dedupe);
                    }
                }
            }
            if (hasLane) {
                for (int i = 0; i < laneScopes.length; i++) {
                    if (laneScopes[i].hasPendingHostFlush()) {
                        laneScopes[i].flushOnHost(dedupe);
                    }
                }
            }
        }
    }

    private static final ConcurrentHashMap<String, RegisteredBeWave> REGISTERED_BE =
        new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, PreLaunchedBeDag> ACTIVE_DAGS =
        new ConcurrentHashMap<>();
    private static final AtomicLong DAG_LAUNCHES = new AtomicLong();
    private static final AtomicLong DAG_TIER_A_ISLANDS = new AtomicLong();
    private static final AtomicLong DAG_TIER_B_ISLANDS = new AtomicLong();
    private static final AtomicLong STATIC_DAG_SKELETON_HITS = new AtomicLong();
    private static final AtomicLong STATIC_DAG_SKELETON_BUILDS = new AtomicLong();

    private RegionTickDagRuntime() {
    }

    public static boolean enabled() {
        if (!KernelSettings.modParallelFast()) {
            return false;
        }
        String raw = System.getProperty(DAG_ENABLED_PROPERTY);
        return raw == null || !raw.equalsIgnoreCase("false");
    }

    /** Registers a world's cached mutex-free BE wave so subsequent ticks can pre-launch disjoint BE islands. */
    public static void registerCachedBeWave(String worldId, Object cacheToken,
                                            ModTopologyWaveRuntime.PreparedWave boundedWave,
                                            LongOpenHashSet vanillaBeChunks,
                                            LongSupplier epochSupplier, long compatEpoch,
                                            int ruleVer, long circuitVer, long adaptiveVer) {
        registerCachedBeWave(worldId, cacheToken, boundedWave, null, vanillaBeChunks,
            epochSupplier, compatEpoch, ruleVer, circuitVer, adaptiveVer);
    }

    /** Registers a world's cached mutex-free BE wave and optional overlapping lane wave. */
    public static void registerCachedBeWave(String worldId, Object cacheToken,
                                            ModTopologyWaveRuntime.PreparedWave boundedWave,
                                            ModTopologyWaveRuntime.PreparedWave laneWave,
                                            LongOpenHashSet vanillaBeChunks,
                                            LongSupplier epochSupplier, long compatEpoch,
                                            int ruleVer, long circuitVer, long adaptiveVer) {
        registerCachedBeWave(worldId, cacheToken, boundedWave, laneWave, vanillaBeChunks,
            epochSupplier, compatEpoch, ruleVer, circuitVer, adaptiveVer, null);
    }

    /** Registers a world's cached BE wave with an optional pre-launch callback invoked on the host
     * thread right before worker execution begins. */
    public static void registerCachedBeWave(String worldId, Object cacheToken,
                                            ModTopologyWaveRuntime.PreparedWave boundedWave,
                                            ModTopologyWaveRuntime.PreparedWave laneWave,
                                            LongOpenHashSet vanillaBeChunks,
                                            LongSupplier epochSupplier, long compatEpoch,
                                            int ruleVer, long circuitVer, long adaptiveVer,
                                            Runnable onBeforeLaunch) {
        registerCachedBeWave(worldId, cacheToken, boundedWave, laneWave, vanillaBeChunks,
            epochSupplier, compatEpoch, ruleVer, circuitVer, adaptiveVer, onBeforeLaunch, null);
    }

    /** Registers a world's cached BE wave with a monotonic wave-sequence supplier invoked on the
     * host thread immediately before pre-launch so region budgeting stays idempotent within a tick. */
    public static void registerCachedBeWave(String worldId, Object cacheToken,
                                            ModTopologyWaveRuntime.PreparedWave boundedWave,
                                            ModTopologyWaveRuntime.PreparedWave laneWave,
                                            LongOpenHashSet vanillaBeChunks,
                                            LongSupplier epochSupplier, long compatEpoch,
                                            int ruleVer, long circuitVer, long adaptiveVer,
                                            Runnable onBeforeLaunch,
                                            LongSupplier onBeforeLaunchSeq) {
        if (worldId == null || cacheToken == null || !isDagEligibleWave(boundedWave, laneWave)) {
            if (worldId != null) {
                REGISTERED_BE.remove(worldId);
            }
            return;
        }
        RegisteredBeWave prev = REGISTERED_BE.get(worldId);
        ModTopologyWaveRuntime.PreparedWave effectiveLane =
            (laneWave != null && laneWave.islandCount() >= 1) ? laneWave : null;
        StaticDagSkeleton inherited = (prev != null && prev.cachedSkeleton != null
            && prev.cachedSkeleton.matches(boundedWave, effectiveLane))
            ? prev.cachedSkeleton : null;
        REGISTERED_BE.put(worldId, new RegisteredBeWave(cacheToken, boundedWave, laneWave, vanillaBeChunks,
            epochSupplier, compatEpoch, ruleVer, circuitVer, adaptiveVer,
            onBeforeLaunch, onBeforeLaunchSeq, inherited));
    }

    /** Clears cached/active DAG state for an unloaded world. */
    public static void evictWorld(String worldId) {
        if (worldId == null) {
            return;
        }
        REGISTERED_BE.remove(worldId);
        RegionTopologyWiring.evictWorld(worldId);
        RegionBudgetScheduler.evictWorld(worldId);
        PreLaunchedBeDag active = ACTIVE_DAGS.remove(worldId);
        if (active != null) {
            active.drainLaunchedOnlyOnHost();
        }
    }

    /** Starts an intra-tick Entity->BE DAG for {@code worldId} when a valid cached BE wave exists. */
    public static PreLaunchedBeDag beginEntityToBeDag(WorkerPool pool, ServerLevel level,
                                                      String worldId,
                                                      LongOpenHashSet parallelEntityChunks,
                                                      LongOpenHashSet hostSerialEntityChunks) {
        if (level == null) {
            return null;
        }
        return beginEntityToBeDagInternal(pool, level, worldId, parallelEntityChunks,
            hostSerialEntityChunks, false);
    }

    /** Offloads intra-tick Entity->BE DAG construction and launch to a {@link WorkerPool} worker
     * while performing only O(1) sequence resolution and stale-DAG drain on the calling host thread.
     * Invokes {@code onReady} on the completing worker as soon as the BE DAG is live. */
    public static CompletableFuture<PreLaunchedBeDag> beginEntityToBeDagAsync(
            WorkerPool pool, ServerLevel level, String worldId,
            LongOpenHashSet parallelEntityChunks, LongOpenHashSet hostSerialEntityChunks,
            Consumer<PreLaunchedBeDag> onReady) {
        if (level == null) {
            return null;
        }
        return beginEntityToBeDagAsyncInternal(pool, level, worldId, parallelEntityChunks,
            hostSerialEntityChunks, onReady, false);
    }

    static CompletableFuture<PreLaunchedBeDag> beginEntityToBeDagAsyncInternal(
            WorkerPool pool, ServerLevel level, String worldId,
            LongOpenHashSet parallelEntityChunks, LongOpenHashSet hostSerialEntityChunks,
            Consumer<PreLaunchedBeDag> onReady, boolean bypassConfigGate) {
        if ((!bypassConfigGate && !enabled()) || pool == null || !pool.accepting() || pool.count() < 2
                || worldId == null || ModWaveScope.active()) {
            return null;
        }
        RegisteredBeWave reg = REGISTERED_BE.get(worldId);
        if (reg == null || !reg.stillValid()) {
            return null;
        }
        PreLaunchedBeDag stale = ACTIVE_DAGS.remove(worldId);
        if (stale != null) {
            stale.drainLaunchedOnlyOnHost();
        }
        long budgetTickSeq = resolveBudgetTickSeqOnHost(reg, level);
        CompletableFuture<PreLaunchedBeDag> future = new CompletableFuture<>();
        Runnable buildTask = () -> {
            try {
                PreLaunchedBeDag dag = buildAndLaunchBeDag(pool, level, worldId, reg, budgetTickSeq,
                    parallelEntityChunks, hostSerialEntityChunks, bypassConfigGate);
                if (dag != null && onReady != null) {
                    onReady.accept(dag);
                }
                future.complete(dag);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        };
        if (!pool.submitFast(buildTask)) {
            buildTask.run();
        }
        return future;
    }

    static PreLaunchedBeDag beginEntityToBeDagInternal(WorkerPool pool, ServerLevel level,
                                                       String worldId,
                                                       LongOpenHashSet parallelEntityChunks,
                                                       LongOpenHashSet hostSerialEntityChunks,
                                                       boolean bypassConfigGate) {
        if ((!bypassConfigGate && !enabled()) || pool == null || !pool.accepting() || pool.count() < 2
                || worldId == null || ModWaveScope.active()) {
            return null;
        }
        RegisteredBeWave reg = REGISTERED_BE.get(worldId);
        if (reg == null || !reg.stillValid()) {
            return null;
        }
        PreLaunchedBeDag stale = ACTIVE_DAGS.remove(worldId);
        if (stale != null) {
            stale.drainLaunchedOnlyOnHost();
        }
        long budgetTickSeq = resolveBudgetTickSeqOnHost(reg, level);
        return buildAndLaunchBeDag(pool, level, worldId, reg, budgetTickSeq,
            parallelEntityChunks, hostSerialEntityChunks, bypassConfigGate);
    }

    private static long resolveBudgetTickSeqOnHost(RegisteredBeWave reg, ServerLevel level) {
        if (reg.onBeforeLaunchSeq != null) {
            return reg.onBeforeLaunchSeq.getAsLong();
        }
        if (reg.onBeforeLaunch != null) {
            reg.onBeforeLaunch.run();
        }
        return level != null ? level.getGameTime() : 0L;
    }

    private static PreLaunchedBeDag buildAndLaunchBeDag(WorkerPool pool, ServerLevel level,
                                                        String worldId, RegisteredBeWave reg,
                                                        long budgetTickSeq,
                                                        LongOpenHashSet parallelEntityChunks,
                                                        LongOpenHashSet hostSerialEntityChunks,
                                                        boolean bypassConfigGate) {
        ModTopologyWaveRuntime.PreparedWave prepared = reg.boundedWave;
        ModTopologyWaveRuntime.SuperIsland[] islands = prepared.islands();
        int n = islands.length;
        LongOpenHashSet vanillaBe = reg.vanillaBeChunks;
        ModTopologyWaveRuntime.PreparedWave lanePrepared = reg.laneWave;
        boolean attachLane = lanePrepared != null && lanePrepared.islandCount() >= 1;
        int ln = attachLane ? lanePrepared.islandCount() : 0;

        RegionTopology.MacroRegionSnapshot topoSnap = RegionTopologyWiring.snapshot(worldId);
        int macroCount = (topoSnap != null && topoSnap.regionCount() >= 2)
            ? Math.min(topoSnap.regionCount(), MAX_MACRO_REGIONS) : 0;
        RegionTopology.MacroRegionSnapshot activeTopo = macroCount >= 2 ? topoSnap : null;

        boolean hasChunkDag = prepared.hasAnyChunkDagPlan();
        long[] parRegMask = new long[n];
        boolean[] parHitGlobal = new boolean[n];
        long[] hostRegMask = new long[n];
        boolean[] hostHitGlobal = new boolean[n];
        long[] vanRegMask = new long[n];
        boolean[] vanHitGlobal = new boolean[n];
        boolean[] parShardTouched = hasChunkDag ? new boolean[n] : null;
        boolean[] hostShardTouched = hasChunkDag ? new boolean[n] : null;
        boolean[] vanShardTouched = hasChunkDag ? new boolean[n] : null;
        long[] laneParRegMask = attachLane ? new long[ln] : null;
        boolean[] laneParHitGlobal = attachLane ? new boolean[ln] : null;
        long[] laneHostRegMask = attachLane ? new long[ln] : null;
        boolean[] laneHostHitGlobal = attachLane ? new boolean[ln] : null;
        long[] laneVanRegMask = attachLane ? new long[ln] : null;
        boolean[] laneVanHitGlobal = attachLane ? new boolean[ln] : null;

        accumulateInvertedGateMasks(parallelEntityChunks, prepared, attachLane ? lanePrepared : null,
            hasChunkDag, activeTopo, macroCount, parRegMask, parHitGlobal, parShardTouched,
            laneParRegMask, laneParHitGlobal);
        accumulateInvertedGateMasks(hostSerialEntityChunks, prepared, attachLane ? lanePrepared : null,
            hasChunkDag, activeTopo, macroCount, hostRegMask, hostHitGlobal, hostShardTouched,
            laneHostRegMask, laneHostHitGlobal);
        accumulateInvertedGateMasks(vanillaBe, prepared, attachLane ? lanePrepared : null,
            hasChunkDag, activeTopo, macroCount, vanRegMask, vanHitGlobal, vanShardTouched,
            laneVanRegMask, laneVanHitGlobal);

        ModTopologyWaveRuntime.PreparedWave effectiveLane = attachLane ? lanePrepared : null;
        StaticDagSkeleton skeleton = reg.cachedSkeleton;
        if (skeleton != null && skeleton.matches(prepared, effectiveLane)) {
            STATIC_DAG_SKELETON_HITS.incrementAndGet();
        } else {
            skeleton = buildStaticDagSkeleton(prepared, effectiveLane);
            reg.cachedSkeleton = skeleton;
            STATIC_DAG_SKELETON_BUILDS.incrementAndGet();
        }

        int flatBoundedCount = skeleton.flatBoundedCount;
        int[] nodeIsland = skeleton.nodeIsland;
        int[] nodeShard = skeleton.nodeShard;
        int[] islandNodeBase = skeleton.islandNodeBase;
        int[] islandTailNode = skeleton.islandTailNode;
        int[] islandNodeCounts = skeleton.islandNodeCounts;

        int baseGate = flatBoundedCount + ln;
        int gatePar = baseGate;
        int gateHost = baseGate + 1;
        int gateVanilla = baseGate + 2;
        int[] gateParByRegion = null;
        int[] gateHostByRegion = null;
        int[] gateVanillaByRegion = null;
        int gateCount = 3;
        if (macroCount >= 2) {
            gateParByRegion = new int[macroCount];
            gateHostByRegion = new int[macroCount];
            gateVanillaByRegion = new int[macroCount];
            for (int r = 0; r < macroCount; r++) {
                gateParByRegion[r] = baseGate + 3 + r;
                gateHostByRegion[r] = baseGate + 3 + macroCount + r;
                gateVanillaByRegion[r] = baseGate + 3 + (macroCount << 1) + r;
            }
            gateCount = 3 + macroCount * 3;
        }
        int totalNodes = baseGate + gateCount;
        int[] allGateIds = new int[gateCount];
        for (int i = 0; i < gateCount; i++) {
            allGateIds[i] = baseGate + i;
        }
        int staticEdges = skeleton.staticEdgeCount;
        int initEdgeCap = Math.max(16, staticEdges + flatBoundedCount * 2 + ln * 3);
        int[] edgeFromBuf = new int[initEdgeCap];
        int[] edgeToBuf = new int[initEdgeCap];
        if (staticEdges > 0) {
            System.arraycopy(skeleton.staticEdgeFrom, 0, edgeFromBuf, 0, staticEdges);
            System.arraycopy(skeleton.staticEdgeTo, 0, edgeToBuf, 0, staticEdges);
        }
        IntArrayList edgeFrom = IntArrayList.wrap(edgeFromBuf, staticEdges);
        IntArrayList edgeTo = IntArrayList.wrap(edgeToBuf, staticEdges);

        int aCount = 0;
        int bCount = 0;
        int hostOnlyCount = 0;
        for (int idx = 0; idx < n; idx++) {
            int shards = prepared.chunkDagShardCount(idx);
            int base = islandNodeBase[idx];
            if (shards == 0) {
                boolean hitsPar = parRegMask[idx] != 0L || parHitGlobal[idx];
                boolean hitsHost = hostRegMask[idx] != 0L || hostHitGlobal[idx];
                boolean hitsVanilla = vanRegMask[idx] != 0L || vanHitGlobal[idx];
                if (hitsPar) {
                    emitGateMaskEdges(parRegMask[idx], parHitGlobal[idx], gatePar, gateParByRegion,
                        base, edgeFrom, edgeTo);
                }
                if (hitsHost) {
                    emitGateMaskEdges(hostRegMask[idx], hostHitGlobal[idx], gateHost, gateHostByRegion,
                        base, edgeFrom, edgeTo);
                }
                if (hitsVanilla) {
                    emitGateMaskEdges(vanRegMask[idx], vanHitGlobal[idx], gateVanilla, gateVanillaByRegion,
                        base, edgeFrom, edgeTo);
                }
                if (!hitsPar && !hitsHost && !hitsVanilla) {
                    aCount++;
                } else if (!hitsHost && !hitsVanilla) {
                    bCount++;
                } else if (!hitsVanilla) {
                    hostOnlyCount++;
                }
                continue;
            }
            boolean touchPar = parShardTouched[idx];
            boolean touchHost = hostShardTouched[idx];
            boolean touchVan = vanShardTouched[idx];
            if (!touchPar && !touchHost && !touchVan) {
                aCount += shards;
            } else {
                long[] keys = prepared.chunkDagKeys(idx);
                for (int k = 0; k < shards; k++) {
                    int rEff = prepared.chunkDagShardRadius(idx, k) + 1;
                    int nodeId = base + k;
                    boolean sPar = touchPar && addChunkHaloGateEdges(keys[k], rEff, parallelEntityChunks,
                        activeTopo, macroCount, gatePar, gateParByRegion, nodeId, edgeFrom, edgeTo);
                    boolean sHost = touchHost && addChunkHaloGateEdges(keys[k], rEff, hostSerialEntityChunks,
                        activeTopo, macroCount, gateHost, gateHostByRegion, nodeId, edgeFrom, edgeTo);
                    boolean sVanilla = touchVan && addChunkHaloGateEdges(keys[k], rEff, vanillaBe,
                        activeTopo, macroCount, gateVanilla, gateVanillaByRegion, nodeId, edgeFrom, edgeTo);
                    if (!sVanilla && !sHost && !sPar) {
                        aCount++;
                    } else if (!sVanilla && !sHost) {
                        bCount++;
                    } else if (!sVanilla) {
                        hostOnlyCount++;
                    }
                }
            }
            int tailNode = islandTailNode[idx];
            if (tailNode >= 0) {
                if (parRegMask[idx] != 0L || parHitGlobal[idx]) {
                    emitGateMaskEdges(parRegMask[idx], parHitGlobal[idx], gatePar, gateParByRegion,
                        tailNode, edgeFrom, edgeTo);
                }
                if (hostRegMask[idx] != 0L || hostHitGlobal[idx]) {
                    emitGateMaskEdges(hostRegMask[idx], hostHitGlobal[idx], gateHost, gateHostByRegion,
                        tailNode, edgeFrom, edgeTo);
                }
                if (vanRegMask[idx] != 0L || vanHitGlobal[idx]) {
                    emitGateMaskEdges(vanRegMask[idx], vanHitGlobal[idx], gateVanilla, gateVanillaByRegion,
                        tailNode, edgeFrom, edgeTo);
                }
            }
        }
        if (aCount == 0 && bCount == 0 && hostOnlyCount == 0 && macroCount < 2) {
            return null;
        }

        long gameTime = level != null ? level.getGameTime() : 0L;
        ModWaveScope.WaveClaimBoard claimBoard = attachLane
            ? new ModWaveScope.WaveClaimBoard(worldId, prepared.declaredOwnerMap(),
                lanePrepared.declaredOwnerMap(), n)
            : new ModWaveScope.WaveClaimBoard(worldId, prepared.declaredOwnerMap());
        ModWaveScope[] scopes = new ModWaveScope[n];
        ModWaveScope[][] chunkChildScopes = hasChunkDag ? new ModWaveScope[n][] : null;
        AtomicLong[] chunkIslandCostAccum = hasChunkDag ? new AtomicLong[n] : null;
        for (int i = 0; i < n; i++) {
            ModTopologyWaveRuntime.SuperIsland island = islands[i];
            scopes[i] = new ModWaveScope(level, worldId, i, skeleton.boundedFootprintKeys[i],
                island.primaryCircuitGroup(), ModDomain.Kind.BLOCK_ENTITY, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
            int shards = prepared.chunkDagShardCount(i);
            if (shards > 0) {
                ModWaveScope[] children = new ModWaveScope[shards];
                for (int k = 0; k < shards; k++) {
                    children[k] = prepared.forkChunkDagSubShard(scopes[i], i, k);
                }
                chunkChildScopes[i] = children;
                chunkIslandCostAccum[i] = new AtomicLong();
            }
        }

        ModWaveScope[] laneScopes = null;
        if (attachLane) {
            ModTopologyWaveRuntime.SuperIsland[] lIslands = lanePrepared.islands();
            laneScopes = new ModWaveScope[ln];
            for (int li = 0; li < ln; li++) {
                ModTopologyWaveRuntime.SuperIsland liObj = lIslands[li];
                int laneNode = flatBoundedCount + li;
                laneScopes[li] = new ModWaveScope(level, worldId, n + li, skeleton.laneFootprintKeys[li],
                    liObj.primaryCircuitGroup(), ModDomain.Kind.BLOCK_ENTITY, liObj.primaryTier(),
                    gameTime, liObj.footprintChunks(), claimBoard);
                if (laneParRegMask[li] != 0L || laneParHitGlobal[li]) {
                    emitGateMaskEdges(laneParRegMask[li], laneParHitGlobal[li], gatePar, gateParByRegion,
                        laneNode, edgeFrom, edgeTo);
                }
                if (laneHostRegMask[li] != 0L || laneHostHitGlobal[li]) {
                    emitGateMaskEdges(laneHostRegMask[li], laneHostHitGlobal[li], gateHost, gateHostByRegion,
                        laneNode, edgeFrom, edgeTo);
                }
                if (laneVanRegMask[li] != 0L || laneVanHitGlobal[li]) {
                    emitGateMaskEdges(laneVanRegMask[li], laneVanHitGlobal[li], gateVanilla, gateVanillaByRegion,
                        laneNode, edgeFrom, edgeTo);
                }
            }
        }
        FlatDagScheduler.Graph graph = FlatDagScheduler.Graph.buildWithGates(
            totalNodes, edgeFrom.elements(), edgeTo.elements(), edgeFrom.size(), allGateIds);
        boolean[] activeMask = bypassConfigGate ? null
            : prepared.selectActiveIslands(worldId, budgetTickSeq, pool.count());
        boolean[] laneActiveMask = (bypassConfigGate || !attachLane) ? null
            : lanePrepared.selectActiveLaneIslands(worldId, budgetTickSeq,
                RegionBudgetScheduler.DOMAIN_BLOCK_ENTITY);
        PreLaunchedBeDag dag = new PreLaunchedBeDag(worldId, reg.cacheToken, prepared,
            reg.epochSupplier, reg.compatEpoch, scopes, chunkChildScopes, chunkIslandCostAccum,
            islandNodeCounts, activeMask, laneActiveMask, budgetTickSeq,
            nodeIsland, nodeShard, flatBoundedCount, pool,
            attachLane ? lanePrepared : null, laneScopes, graph, gatePar, gateHost, gateVanilla,
            activeTopo, gateParByRegion, gateHostByRegion, gateVanillaByRegion, allGateIds);
        ACTIVE_DAGS.put(worldId, dag);
        if (vanillaBe == null || vanillaBe.isEmpty()) {
            dag.releaseAllVanillaGates();
        }
        DAG_LAUNCHES.incrementAndGet();
        DAG_TIER_A_ISLANDS.addAndGet(aCount);
        DAG_TIER_B_ISLANDS.addAndGet(bCount);
        return dag;
    }

    /** Releases the host-entity gate for a single macro-region on {@code worldId}'s active BE DAG. */
    public static void releaseMacroRegionHostGate(String worldId, int regionId) {
        if (worldId == null || regionId < 0) {
            return;
        }
        PreLaunchedBeDag active = ACTIVE_DAGS.get(worldId);
        if (active != null) {
            active.releaseMacroRegionHostGate(regionId);
        }
    }

    /** Releases the host-entity gate on {@code worldId}'s active BE DAG once all host-serial
     * entities finish, allowing player-adjacent BE shards to overlap BE scanning and vanilla BEs. */
    public static void releaseHostEntitiesGate(String worldId) {
        if (worldId == null) {
            return;
        }
        PreLaunchedBeDag active = ACTIVE_DAGS.get(worldId);
        if (active != null) {
            active.releaseHostEntitiesGate();
        }
    }

    /** Returns the currently active pre-launched BE DAG for {@code worldId} without consuming it. */
    public static PreLaunchedBeDag peekActiveBeDag(String worldId) {
        return worldId != null ? ACTIVE_DAGS.get(worldId) : null;
    }

    /** Releases all vanilla-BE gates on {@code worldId}'s active pre-launched DAG if present. */
    public static void releaseAllVanillaGates(String worldId) {
        PreLaunchedBeDag dag = peekActiveBeDag(worldId);
        if (dag != null) {
            dag.releaseAllVanillaGates();
        }
    }

    /** Consumes the active pre-launched BE DAG for {@code worldId} if its token matches {@code cacheToken}. */
    public static PreLaunchedBeDag consumeActiveBeDag(String worldId, Object cacheToken) {
        if (worldId == null) {
            return null;
        }
        PreLaunchedBeDag dag = ACTIVE_DAGS.remove(worldId);
        if (dag == null) {
            return null;
        }
        if (dag.matchesToken(cacheToken)) {
            return dag;
        }
        dag.drainLaunchedOnlyOnHost();
        return null;
    }

    /** Drains any stale pre-launched BE DAG and returns executed unit actions when non-empty. */
    public static java.util.Set<Runnable> drainAndCollectExecutedActions(String worldId) {
        if (worldId == null) {
            return null;
        }
        PreLaunchedBeDag dag = ACTIVE_DAGS.remove(worldId);
        if (dag == null) {
            return null;
        }
        dag.drainLaunchedOnlyOnHost();
        if (!dag.hadAnyExecutedWork()) {
            return null;
        }
        int totalUnits = 0;
        for (int i = 0; i < dag.flatNodeExecutedFlags.length; i++) {
            if (!dag.flatNodeExecutedFlags[i].get()) {
                continue;
            }
            int islandIdx = dag.nodeIsland[i];
            int shard = dag.nodeShard[i];
            if (shard == -1) {
                totalUnits += dag.islands[islandIdx].units().size();
            } else if (shard >= 0) {
                var shardUnits = dag.prepared.chunkDagShardUnits(islandIdx, shard);
                if (shardUnits != null) {
                    totalUnits += shardUnits.length;
                }
            } else {
                var tailUnits = dag.prepared.chunkDagTailUnits(islandIdx);
                if (tailUnits != null) {
                    totalUnits += tailUnits.length;
                }
            }
        }
        if (dag.laneIslands != null && dag.laneExecutedFlags != null) {
            for (int i = 0; i < dag.laneIslands.length; i++) {
                if (dag.laneExecutedFlags[i].get()) {
                    totalUnits += dag.laneIslands[i].units().size();
                }
            }
        }
        java.util.Set<Runnable> executed = java.util.Collections.newSetFromMap(
            new java.util.IdentityHashMap<>(Math.max(64, totalUnits)));
        for (int i = 0; i < dag.flatNodeExecutedFlags.length; i++) {
            if (!dag.flatNodeExecutedFlags[i].get()) {
                continue;
            }
            int islandIdx = dag.nodeIsland[i];
            int shard = dag.nodeShard[i];
            if (shard == -1) {
                var units = dag.islands[islandIdx].units();
                for (int u = 0, un = units.size(); u < un; u++) {
                    executed.add(units.get(u).action());
                }
            } else if (shard >= 0) {
                var shardUnits = dag.prepared.chunkDagShardUnits(islandIdx, shard);
                if (shardUnits != null) {
                    for (int u = 0; u < shardUnits.length; u++) {
                        executed.add(shardUnits[u].action());
                    }
                }
            } else {
                var tailUnits = dag.prepared.chunkDagTailUnits(islandIdx);
                if (tailUnits != null) {
                    for (int u = 0; u < tailUnits.length; u++) {
                        executed.add(tailUnits[u].action());
                    }
                }
            }
        }
        if (dag.laneIslands != null && dag.laneExecutedFlags != null) {
            for (int i = 0; i < dag.laneIslands.length; i++) {
                if (dag.laneExecutedFlags[i].get()) {
                    var units = dag.laneIslands[i].units();
                    for (int u = 0, un = units.size(); u < un; u++) {
                        executed.add(units.get(u).action());
                    }
                }
            }
        }
        return executed;
    }

    /** Drains any stale pre-launched BE DAG, returning true if any island executed and appending
     * only executed actions matching {@code fallbackFilter} to avoid per-drain map churn. */
    public static boolean drainActiveBeDagForFallback(
            String worldId,
            java.util.function.Predicate<Runnable> fallbackFilter,
            java.util.List<Runnable> outFallback) {
        if (worldId == null) {
            return false;
        }
        PreLaunchedBeDag dag = ACTIVE_DAGS.remove(worldId);
        if (dag == null) {
            return false;
        }
        dag.drainLaunchedOnlyOnHost();
        if (!dag.hadAnyExecutedWork()) {
            return false;
        }
        if (fallbackFilter != null && outFallback != null) {
            for (int i = 0; i < dag.flatNodeExecutedFlags.length; i++) {
                if (!dag.flatNodeExecutedFlags[i].get()) {
                    continue;
                }
                int islandIdx = dag.nodeIsland[i];
                int shard = dag.nodeShard[i];
                if (shard == -1) {
                    var units = dag.islands[islandIdx].units();
                    for (int u = 0, un = units.size(); u < un; u++) {
                        Runnable act = units.get(u).action();
                        if (fallbackFilter.test(act)) {
                            outFallback.add(act);
                        }
                    }
                } else if (shard >= 0) {
                    var shardUnits = dag.prepared.chunkDagShardUnits(islandIdx, shard);
                    if (shardUnits != null) {
                        for (int u = 0; u < shardUnits.length; u++) {
                            Runnable act = shardUnits[u].action();
                            if (fallbackFilter.test(act)) {
                                outFallback.add(act);
                            }
                        }
                    }
                } else {
                    var tailUnits = dag.prepared.chunkDagTailUnits(islandIdx);
                    if (tailUnits != null) {
                        for (int u = 0; u < tailUnits.length; u++) {
                            Runnable act = tailUnits[u].action();
                            if (fallbackFilter.test(act)) {
                                outFallback.add(act);
                            }
                        }
                    }
                }
            }
            if (dag.laneIslands != null && dag.laneExecutedFlags != null) {
                for (int i = 0; i < dag.laneIslands.length; i++) {
                    if (dag.laneExecutedFlags[i].get()) {
                        var units = dag.laneIslands[i].units();
                        for (int u = 0, un = units.size(); u < un; u++) {
                            Runnable act = units.get(u).action();
                            if (fallbackFilter.test(act)) {
                                outFallback.add(act);
                            }
                        }
                    }
                }
            }
        }
        return true;
    }

    /** Ensures any pre-launched BE DAG for {@code worldId} is fully drained if BE ticking is skipped. */
    public static void ensureDrained(String worldId) {
        if (worldId == null) {
            return;
        }
        PreLaunchedBeDag dag = ACTIVE_DAGS.remove(worldId);
        if (dag != null) {
            dag.drainLaunchedOnlyOnHost();
        }
    }

    private static StaticDagSkeleton buildStaticDagSkeleton(
            ModTopologyWaveRuntime.PreparedWave prepared,
            ModTopologyWaveRuntime.PreparedWave lanePrepared) {
        int boundedOrderEpoch = prepared.orderEpoch();
        int laneOrderEpoch = lanePrepared != null ? lanePrepared.orderEpoch() : 0;
        ModTopologyWaveRuntime.SuperIsland[] islands = prepared.islands();
        int n = islands.length;
        int[] order = prepared.dispatchOrderSnapshot();
        int ln = lanePrepared != null ? lanePrepared.islandCount() : 0;

        int flatBoundedCount = 0;
        for (int s = 0; s < n; s++) {
            int idx = order[s];
            int shards = prepared.chunkDagShardCount(idx);
            flatBoundedCount += shards > 0 ? (shards + (prepared.chunkDagHasTail(idx) ? 1 : 0)) : 1;
        }
        int[] nodeIsland = new int[flatBoundedCount];
        int[] nodeShard = new int[flatBoundedCount];
        int[] islandNodeBase = new int[n];
        int[] islandTailNode = new int[n];
        int[] islandNodeCounts = new int[n];
        String[] boundedFootprintKeys = new String[n];
        java.util.Arrays.fill(islandTailNode, -1);
        for (int i = 0; i < n; i++) {
            boundedFootprintKeys[i] = islands[i].adaptiveFootprintKey();
        }

        IntArrayList edgeFrom = new IntArrayList(Math.max(16, flatBoundedCount * 2 + ln * 4));
        IntArrayList edgeTo = new IntArrayList(Math.max(16, flatBoundedCount * 2 + ln * 4));
        int cursor = 0;
        for (int s = 0; s < n; s++) {
            int idx = order[s];
            int shards = prepared.chunkDagShardCount(idx);
            islandNodeBase[idx] = cursor;
            if (shards == 0) {
                islandNodeCounts[idx] = 1;
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = -1;
                cursor++;
                continue;
            }
            int base = cursor;
            boolean hasTail = prepared.chunkDagHasTail(idx);
            islandNodeCounts[idx] = shards + (hasTail ? 1 : 0);
            for (int k = 0; k < shards; k++) {
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = k;
                cursor++;
            }
            int tailNode = -1;
            if (hasTail) {
                tailNode = cursor;
                islandTailNode[idx] = tailNode;
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = -2;
                cursor++;
            }
            FlatDagScheduler.Graph sub = prepared.chunkDagGraph(idx);
            for (int u = 0; u < shards; u++) {
                int eStart = sub.edgeStart(u);
                int eEnd = sub.edgeEnd(u);
                if (eStart == eEnd) {
                    if (tailNode >= 0) {
                        edgeFrom.add(base + u);
                        edgeTo.add(tailNode);
                    }
                } else {
                    for (int e = eStart; e < eEnd; e++) {
                        edgeFrom.add(base + u);
                        edgeTo.add(base + sub.edgeTarget(e));
                    }
                }
            }
        }

        ModTopologyWaveRuntime.appendIslandConflictEdges(
            prepared, islandNodeBase, islandTailNode, edgeFrom, edgeTo);

        String[] laneFootprintKeys = null;
        if (ln > 0) {
            ModTopologyWaveRuntime.SuperIsland[] lIslands = lanePrepared.islands();
            laneFootprintKeys = new String[ln];
            for (int li = 0; li < ln; li++) {
                ModTopologyWaveRuntime.SuperIsland liObj = lIslands[li];
                laneFootprintKeys[li] = liObj.adaptiveFootprintKey();
                LongOpenHashSet lChunks = liObj.footprintChunks();
                int laneNode = flatBoundedCount + li;
                IntOpenHashSet touchedBounded = new IntOpenHashSet(4);
                var lIt = lChunks.iterator();
                while (lIt.hasNext()) {
                    long lChunk = lIt.nextLong();
                    int lcx = ChunkPos.getX(lChunk);
                    int lcz = ChunkPos.getZ(lChunk);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            prepared.forEachOwnerIsland(ChunkPos.asLong(lcx + dx, lcz + dz), bOwner -> {
                                if (touchedBounded.add(bOwner)) {
                                    int bShards = prepared.chunkDagShardCount(bOwner);
                                    if (bShards == 0) {
                                        edgeFrom.add(islandNodeBase[bOwner]);
                                        edgeTo.add(laneNode);
                                    } else {
                                        int bBase = islandNodeBase[bOwner];
                                        long[] bKeys = prepared.chunkDagKeys(bOwner);
                                        for (int u = 0; u < bShards; u++) {
                                            int checkR = prepared.chunkDagShardRadius(bOwner, u) + 1;
                                            if (ModTopologyWaveRuntime.chunkOverlapsSetWithinRadius(
                                                    bKeys[u], lChunks, checkR)) {
                                                edgeFrom.add(bBase + u);
                                                edgeTo.add(laneNode);
                                            }
                                        }
                                        if (islandTailNode[bOwner] >= 0
                                                && prepared.chunkDagTailOverlaps(bOwner, lChunks)) {
                                            edgeFrom.add(islandTailNode[bOwner]);
                                            edgeTo.add(laneNode);
                                        }
                                    }
                                }
                            });
                        }
                    }
                }
                IntOpenHashSet touchedPrevLane = ln > 1 ? new IntOpenHashSet(4) : null;
                if (touchedPrevLane != null) {
                    int curLi = li;
                    int laneBase = flatBoundedCount;
                    var llIt = lChunks.iterator();
                    while (llIt.hasNext()) {
                        long lChunk = llIt.nextLong();
                        int lcx = ChunkPos.getX(lChunk);
                        int lcz = ChunkPos.getZ(lChunk);
                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                lanePrepared.forEachOwnerIsland(ChunkPos.asLong(lcx + dx, lcz + dz), prevLi -> {
                                    if (prevLi < curLi && touchedPrevLane.add(prevLi)) {
                                        edgeFrom.add(laneBase + prevLi);
                                        edgeTo.add(laneNode);
                                    }
                                });
                            }
                        }
                    }
                }
            }
        }
        int staticCount = edgeFrom.size();
        int[] staticFrom = staticCount > 0 ? java.util.Arrays.copyOf(edgeFrom.elements(), staticCount) : new int[0];
        int[] staticTo = staticCount > 0 ? java.util.Arrays.copyOf(edgeTo.elements(), staticCount) : new int[0];
        return new StaticDagSkeleton(prepared, boundedOrderEpoch, lanePrepared, laneOrderEpoch,
            flatBoundedCount, nodeIsland, nodeShard, islandNodeBase, islandTailNode, islandNodeCounts,
            boundedFootprintKeys, laneFootprintKeys, staticFrom, staticTo, staticCount);
    }

    public static long dagLaunches() {
        return DAG_LAUNCHES.get();
    }

    public static long tierAIslandsLaunched() {
        return DAG_TIER_A_ISLANDS.get();
    }

    public static long tierBIslandsLaunched() {
        return DAG_TIER_B_ISLANDS.get();
    }

    public static long staticDagSkeletonHits() {
        return STATIC_DAG_SKELETON_HITS.get();
    }

    public static long staticDagSkeletonBuilds() {
        return STATIC_DAG_SKELETON_BUILDS.get();
    }

    /** Inverted O(|targetSet|) gate-mask accumulator: probes prepared island owner maps once per
     * chunk in {@code targetSet} instead of intersecting every BE island footprint twice. */
    private static void accumulateInvertedGateMasks(
            LongOpenHashSet targetSet,
            ModTopologyWaveRuntime.PreparedWave prepared,
            ModTopologyWaveRuntime.PreparedWave lanePrepared,
            boolean hasChunkDag,
            RegionTopology.MacroRegionSnapshot topo, int macroCount,
            long[] boundedRegMask, boolean[] boundedHitGlobal, boolean[] shardIslandTouched,
            long[] laneRegMask, boolean[] laneHitGlobal) {
        if (targetSet == null || targetSet.isEmpty()) {
            return;
        }
        LongIterator it = targetSet.iterator();
        while (it.hasNext()) {
            long nk = it.nextLong();
            final int r = topo != null ? topo.macroRegionOfChunkPos(nk) : -1;
            final boolean inRegion = r >= 0 && r < macroCount;
            final long bit = inRegion ? (1L << r) : 0L;
            prepared.forEachOwnerIsland(nk, idx -> {
                if (inRegion) {
                    boundedRegMask[idx] |= bit;
                } else {
                    boundedHitGlobal[idx] = true;
                }
                if (hasChunkDag && prepared.chunkDagShardCount(idx) > 0) {
                    shardIslandTouched[idx] = true;
                }
            });
            if (hasChunkDag) {
                int cx = ChunkPos.getX(nk);
                int cz = ChunkPos.getZ(nk);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0) {
                            continue;
                        }
                        prepared.forEachOwnerIsland(ChunkPos.asLong(cx + dx, cz + dz), idx -> {
                            if (prepared.chunkDagShardCount(idx) > 0) {
                                shardIslandTouched[idx] = true;
                            }
                        });
                    }
                }
            }
            if (lanePrepared != null) {
                lanePrepared.forEachOwnerIsland(nk, li -> {
                    if (inRegion) {
                        laneRegMask[li] |= bit;
                    } else {
                        laneHitGlobal[li] = true;
                    }
                });
            }
        }
    }

    private static boolean addChunkHaloGateEdges(long chunkKey, int radius, LongOpenHashSet targetSet,
                                                 RegionTopology.MacroRegionSnapshot topo, int macroCount,
                                                 int globalGate, int[] regionGates, int targetNode,
                                                 IntArrayList edgeFrom, IntArrayList edgeTo) {
        if (targetSet == null || targetSet.isEmpty()) {
            return false;
        }
        int cx = ChunkPos.getX(chunkKey);
        int cz = ChunkPos.getZ(chunkKey);
        int rBound = Math.max(1, radius);
        long regionMask = 0L;
        boolean hitGlobal = false;
        for (int dx = -rBound; dx <= rBound; dx++) {
            for (int dz = -rBound; dz <= rBound; dz++) {
                long nk = ChunkPos.asLong(cx + dx, cz + dz);
                if (!targetSet.contains(nk)) {
                    continue;
                }
                if (topo != null) {
                    int r = topo.macroRegionOfChunkPos(nk);
                    if (r >= 0 && r < macroCount) {
                        regionMask |= (1L << r);
                    } else {
                        hitGlobal = true;
                    }
                } else {
                    hitGlobal = true;
                    break;
                }
            }
            if (topo == null && hitGlobal) {
                break;
            }
        }
        if (regionMask == 0L && !hitGlobal) {
            return false;
        }
        emitGateMaskEdges(regionMask, hitGlobal, globalGate, regionGates, targetNode, edgeFrom, edgeTo);
        return true;
    }

    private static void emitGateMaskEdges(long regionMask, boolean hitGlobal, int globalGate,
                                          int[] regionGates, int targetNode,
                                          IntArrayList edgeFrom, IntArrayList edgeTo) {
        if (regionGates != null) {
            long bits = regionMask;
            while (bits != 0L) {
                int r = Long.numberOfTrailingZeros(bits);
                bits &= bits - 1L;
                edgeFrom.add(regionGates[r]);
                edgeTo.add(targetNode);
            }
        }
        if (hitGlobal) {
            edgeFrom.add(globalGate);
            edgeTo.add(targetNode);
        }
    }
}
