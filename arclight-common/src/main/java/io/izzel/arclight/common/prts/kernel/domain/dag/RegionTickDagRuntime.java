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
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Region-level intra-tick DAG builder backed by {@link FlatDagScheduler}. Pre-launches disjoint
 * Tier-A mod BE islands concurrently with the entity wave, unlocks Tier-B islands and eligible
 * mod lanes via a held gate once parallel entities settle, and completes Tier-C/remaining lanes
 * through a single unified DAG await without intermediate wave barriers.
 */
public final class RegionTickDagRuntime {

    public static final String DAG_ENABLED_PROPERTY = "arclight.prts.regionTickDag";

    private record RegisteredBeWave(Object cacheToken,
                                    ModTopologyWaveRuntime.PreparedWave boundedWave,
                                    ModTopologyWaveRuntime.PreparedWave laneWave,
                                    LongOpenHashSet vanillaBeChunks,
                                    LongSupplier epochSupplier,
                                    long compatEpoch,
                                    int ruleVer,
                                    long circuitVer,
                                    long adaptiveVer) {
        boolean stillValid() {
            return isDagEligibleWave(boundedWave, laneWave)
                && epochSupplier.getAsLong() == compatEpoch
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
        private final ModTopologyWaveRuntime.PreparedWave lanePrepared;
        private final ModTopologyWaveRuntime.SuperIsland[] laneIslands;
        private final ModWaveScope[] laneScopes;
        private final ConcurrentLinkedQueue<ModTopologyWaveRuntime.SuperIsland> laneRejected;
        private final ModWaveScope[][] chunkChildScopes;
        private final AtomicLong[] chunkIslandCostAccum;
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
        private final FlatDagScheduler.Execution execution;
        private volatile boolean tierBLaunched;
        private volatile boolean hostEntitiesReleased;
        private volatile boolean laneWaveActive;
        private boolean consumed;

        PreLaunchedBeDag(String worldId, Object cacheToken,
                         ModTopologyWaveRuntime.PreparedWave prepared,
                         LongSupplier epochSupplier, long expectedEpoch,
                         ModWaveScope[] scopes, ModWaveScope[][] chunkChildScopes,
                         AtomicLong[] chunkIslandCostAccum,
                         int[] nodeIsland, int[] nodeShard, int flatBoundedCount,
                         WorkerPool pool,
                         ModTopologyWaveRuntime.PreparedWave lanePrepared,
                         ModWaveScope[] laneScopes,
                         FlatDagScheduler.Graph graph,
                         int gateParEntities, int gateHostEntities, int gateVanillaBe) {
            this.worldId = worldId;
            this.cacheToken = cacheToken;
            this.prepared = prepared;
            this.epochSupplier = epochSupplier;
            this.expectedEpoch = expectedEpoch;
            this.scopes = scopes;
            this.chunkChildScopes = chunkChildScopes;
            this.chunkIslandCostAccum = chunkIslandCostAccum;
            this.islands = prepared.islands();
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
            FlatDagScheduler.LaneGate laneGate = this.laneCount > 0 ? this::gateLaneNode : null;
            this.execution = FlatDagScheduler.launchAsync(
                pool,
                graph,
                this::runDagNode,
                laneGate,
                Math.max(1, pool.count()),
                new int[]{gateParEntities, gateHostEntities, gateVanillaBe});
        }

        private boolean gateLaneNode(WorkerPool targetPool, int nodeId, Runnable body) {
            if (nodeId < flatBoundedCount || nodeId >= flatBoundedCount + laneCount) {
                return false;
            }
            int laneIdx = nodeId - flatBoundedCount;
            String[] mutexes = laneIslands[laneIdx].processMutexKeys();
            if (mutexes.length == 0) {
                return false;
            }
            boolean accepted = ModLaneCoordinator.submitExclusive(targetPool, mutexes, body, null);
            if (!accepted) {
                laneRejectedFlags[laneIdx] = true;
                laneRejected.add(laneIslands[laneIdx]);
                body.run();
            }
            return true;
        }

        private void runDagNode(int nodeId) {
            if (nodeId < flatBoundedCount) {
                flatNodeExecutedFlags[nodeId].set(true);
                int islandIdx = nodeIsland[nodeId];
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
                    AtomicLong acc = chunkIslandCostAccum != null ? chunkIslandCostAccum[islandIdx] : null;
                    if (acc != null) {
                        acc.addAndGet(elapsed);
                    } else {
                        prepared.recordIslandCostExternal(islandIdx, elapsed);
                    }
                }
                return;
            }
            int laneIdx = nodeId - flatBoundedCount;
            if (laneIdx < laneCount && !laneRejectedFlags[laneIdx]) {
                laneExecutedFlags[laneIdx].set(true);
                long t0 = System.nanoTime();
                try {
                    ModTopologyWaveRuntime.executeIslandOnCurrentThread(
                        worldId, laneIslands[laneIdx], laneScopes[laneIdx]);
                } finally {
                    lanePrepared.recordIslandCostExternal(laneIdx, System.nanoTime() - t0);
                }
            }
        }

        public boolean laneWaveExecuted() {
            return laneWaveActive;
        }

        /** Releases Tier-B BE islands and parallel-entity-blocked lanes once parallel entities complete. */
        public void releaseTierBAfterParallelEntities() {
            if (tierBLaunched) {
                return;
            }
            tierBLaunched = true;
            if (epochSupplier.getAsLong() != expectedEpoch || !pool.accepting()) {
                return;
            }
            execution.releaseGate(gateParEntities);
        }

        /** Releases BE shards/islands blocked only by host-serial entities once entity ticking finishes. */
        public void releaseHostEntitiesGate() {
            if (hostEntitiesReleased) {
                return;
            }
            hostEntitiesReleased = true;
            if (epochSupplier.getAsLong() != expectedEpoch || !pool.accepting()) {
                return;
            }
            execution.releaseGate(gateParEntities);
            execution.releaseGate(gateHostEntities);
        }

        /** Steals one ready BE island or chunk-DAG shard on the host thread. */
        public boolean tryStealTailOnHost() {
            return execution.tryStealOne();
        }

        public Object cacheToken() {
            return cacheToken;
        }

        public boolean matchesToken(Object token) {
            return token != null && token == this.cacheToken;
        }

        /** Opens remaining gates, overlaps host work, awaits the single DAG, and flushes all
         * ModWaveScopes deterministically on the host thread. */
        public void finishRemainingOnHost(ServerLevel level, Runnable hostOverlapWork) {
            if (consumed) {
                return;
            }
            consumed = true;
            execution.releaseGate(gateParEntities);
            execution.releaseGate(gateHostEntities);
            execution.releaseGate(gateVanillaBe);
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            execution.await(false, true);
            if (chunkIslandCostAccum != null) {
                for (int i = 0; i < chunkIslandCostAccum.length; i++) {
                    AtomicLong acc = chunkIslandCostAccum[i];
                    if (acc != null) {
                        long elapsed = acc.get();
                        if (elapsed > 0L) {
                            prepared.recordIslandCostExternal(i, elapsed);
                        }
                    }
                }
            }
            if (laneWaveActive) {
                lanePrepared.refreshOrderExternal(worldId, ModDomain.Kind.BLOCK_ENTITY);
            }
            prepared.refreshOrderExternal(worldId, ModDomain.Kind.BLOCK_ENTITY);
            flushAllScopes();
            if (laneRejected != null && !laneRejected.isEmpty()) {
                ModTopologyWaveRuntime.SuperIsland rej;
                while ((rej = laneRejected.poll()) != null) {
                    var units = rej.units();
                    for (int i = 0, un = units.size(); i < un; i++) {
                        units.get(i).action().run();
                    }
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

        /** Cancels unstarted gated nodes and drains already-launched islands on cache mismatch. */
        public void drainLaunchedOnlyOnHost() {
            if (consumed) {
                return;
            }
            consumed = true;
            execution.cancelUnstartedAndReleaseGates(gateParEntities, gateHostEntities, gateVanillaBe);
            execution.await(false, false);
            laneWaveActive = false;
            flushAllScopes();
        }

        private void flushAllScopes() {
            int n = scopes.length;
            if (chunkChildScopes != null) {
                for (int i = 0; i < n; i++) {
                    ModWaveScope[] children = chunkChildScopes[i];
                    if (children != null) {
                        ModWaveScope parent = scopes[i];
                        for (int s = 0; s < children.length; s++) {
                            parent.mergeSubShard(children[s]);
                        }
                    }
                }
            }
            int comparatorIslands = 0;
            for (int i = 0; i < n; i++) {
                if (scopes[i].hasDeferredComparators()) {
                    comparatorIslands++;
                }
            }
            if (laneScopes != null) {
                for (int i = 0; i < laneScopes.length; i++) {
                    if (laneScopes[i].hasDeferredComparators()) {
                        comparatorIslands++;
                    }
                }
            }
            LongOpenHashSet dedupe = comparatorIslands > 1 ? new LongOpenHashSet(16) : null;
            for (int i = 0; i < n; i++) {
                scopes[i].flushOnHost(dedupe);
            }
            if (laneScopes != null) {
                for (int i = 0; i < laneScopes.length; i++) {
                    laneScopes[i].flushOnHost(dedupe);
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
        if (worldId == null || cacheToken == null || !isDagEligibleWave(boundedWave, laneWave)) {
            if (worldId != null) {
                REGISTERED_BE.remove(worldId);
            }
            return;
        }
        REGISTERED_BE.put(worldId, new RegisteredBeWave(cacheToken, boundedWave, laneWave, vanillaBeChunks,
            epochSupplier, compatEpoch, ruleVer, circuitVer, adaptiveVer));
    }

    /** Clears cached/active DAG state for an unloaded world. */
    public static void evictWorld(String worldId) {
        if (worldId == null) {
            return;
        }
        REGISTERED_BE.remove(worldId);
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
        ModTopologyWaveRuntime.PreparedWave prepared = reg.boundedWave;
        ModTopologyWaveRuntime.SuperIsland[] islands = prepared.islands();
        int n = islands.length;
        int[] order = prepared.dispatchOrderSnapshot();
        int aCount = 0;
        int bCount = 0;
        int hostOnlyCount = 0;
        LongOpenHashSet vanillaBe = reg.vanillaBeChunks;
        ModTopologyWaveRuntime.PreparedWave lanePrepared = reg.laneWave;
        boolean attachLane = lanePrepared != null && lanePrepared.islandCount() >= 1;
        int ln = attachLane ? lanePrepared.islandCount() : 0;

        byte[] islandGateMask = new byte[n];
        int flatBoundedCount = 0;
        for (int s = 0; s < n; s++) {
            int idx = order[s];
            int shards = prepared.chunkDagShardCount(idx);
            if (shards > 0) {
                flatBoundedCount += shards + (prepared.chunkDagHasTail(idx) ? 1 : 0);
                long[] keys = prepared.chunkDagKeys(idx);
                for (int k = 0; k < shards; k++) {
                    boolean sVanilla = chunkHaloOverlaps(keys[k], vanillaBe);
                    boolean sHost = chunkHaloOverlaps(keys[k], hostSerialEntityChunks);
                    boolean sPar = chunkHaloOverlaps(keys[k], parallelEntityChunks);
                    if (!sVanilla && !sHost && !sPar) {
                        aCount++;
                    } else if (!sVanilla && !sHost) {
                        bCount++;
                    } else if (!sVanilla) {
                        hostOnlyCount++;
                    }
                }
                LongOpenHashSet chunks = islands[idx].footprintChunks();
                byte mask = 0;
                if (overlapsAny(chunks, parallelEntityChunks)) {
                    mask |= 1;
                }
                if (overlapsAny(chunks, hostSerialEntityChunks)) {
                    mask |= 2;
                }
                if (overlapsAny(chunks, vanillaBe)) {
                    mask |= 4;
                }
                islandGateMask[idx] = mask;
            } else {
                flatBoundedCount += 1;
                LongOpenHashSet chunks = islands[idx].footprintChunks();
                boolean hitsVanilla = overlapsAny(chunks, vanillaBe);
                boolean hitsHost = overlapsAny(chunks, hostSerialEntityChunks);
                boolean hitsPar = overlapsAny(chunks, parallelEntityChunks);
                byte mask = 0;
                if (hitsPar) {
                    mask |= 1;
                }
                if (hitsHost) {
                    mask |= 2;
                }
                if (hitsVanilla) {
                    mask |= 4;
                }
                islandGateMask[idx] = mask;
                if (mask == 0) {
                    aCount++;
                } else if (mask == 1) {
                    bCount++;
                } else if (!hitsVanilla) {
                    hostOnlyCount++;
                }
            }
        }
        if (aCount == 0 && bCount == 0 && hostOnlyCount == 0) {
            return null;
        }

        long gameTime = level != null ? level.getGameTime() : 0L;
        ModWaveScope.WaveClaimBoard claimBoard = attachLane
            ? new ModWaveScope.WaveClaimBoard(worldId, prepared.declaredOwnerMap(),
                lanePrepared.declaredOwnerMap(), n)
            : new ModWaveScope.WaveClaimBoard(worldId, prepared.declaredOwnerMap());
        ModWaveScope[] scopes = new ModWaveScope[n];
        for (int i = 0; i < n; i++) {
            ModTopologyWaveRuntime.SuperIsland island = islands[i];
            scopes[i] = new ModWaveScope(level, worldId, i, island.adaptiveFootprintKey(),
                island.primaryCircuitGroup(), ModDomain.Kind.BLOCK_ENTITY, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
        }

        int gatePar = flatBoundedCount + ln;
        int gateHost = flatBoundedCount + ln + 1;
        int gateVanilla = flatBoundedCount + ln + 2;
        int totalNodes = flatBoundedCount + ln + 3;
        IntArrayList edgeFrom = new IntArrayList(flatBoundedCount * 3 + ln * 4);
        IntArrayList edgeTo = new IntArrayList(flatBoundedCount * 3 + ln * 4);
        int[] nodeIsland = new int[flatBoundedCount];
        int[] nodeShard = new int[flatBoundedCount];
        int[] islandNodeBase = new int[n];
        int[] islandTailNode = new int[n];
        java.util.Arrays.fill(islandTailNode, -1);
        ModWaveScope[][] chunkChildScopes = prepared.hasAnyChunkDagPlan() ? new ModWaveScope[n][] : null;
        AtomicLong[] chunkIslandCostAccum = prepared.hasAnyChunkDagPlan() ? new AtomicLong[n] : null;

        int cursor = 0;
        for (int s = 0; s < n; s++) {
            int idx = order[s];
            int shards = prepared.chunkDagShardCount(idx);
            byte mask = islandGateMask[idx];
            islandNodeBase[idx] = cursor;
            if (shards == 0) {
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = -1;
                if ((mask & 1) != 0) {
                    edgeFrom.add(gatePar);
                    edgeTo.add(cursor);
                }
                if ((mask & 2) != 0) {
                    edgeFrom.add(gateHost);
                    edgeTo.add(cursor);
                }
                if ((mask & 4) != 0) {
                    edgeFrom.add(gateVanilla);
                    edgeTo.add(cursor);
                }
                cursor++;
                continue;
            }
            int base = cursor;
            long[] keys = prepared.chunkDagKeys(idx);
            ModWaveScope[] children = new ModWaveScope[shards];
            for (int k = 0; k < shards; k++) {
                children[k] = scopes[idx].forkSubShard(keys[k]);
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = k;
                if ((mask & 1) != 0 && chunkHaloOverlaps(keys[k], parallelEntityChunks)) {
                    edgeFrom.add(gatePar);
                    edgeTo.add(cursor);
                }
                if ((mask & 2) != 0 && chunkHaloOverlaps(keys[k], hostSerialEntityChunks)) {
                    edgeFrom.add(gateHost);
                    edgeTo.add(cursor);
                }
                if ((mask & 4) != 0 && chunkHaloOverlaps(keys[k], vanillaBe)) {
                    edgeFrom.add(gateVanilla);
                    edgeTo.add(cursor);
                }
                cursor++;
            }
            chunkChildScopes[idx] = children;
            chunkIslandCostAccum[idx] = new AtomicLong();
            int tailNode = -1;
            if (prepared.chunkDagHasTail(idx)) {
                tailNode = cursor;
                islandTailNode[idx] = tailNode;
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = -2;
                if ((mask & 1) != 0) {
                    edgeFrom.add(gatePar);
                    edgeTo.add(tailNode);
                }
                if ((mask & 2) != 0) {
                    edgeFrom.add(gateHost);
                    edgeTo.add(tailNode);
                }
                if ((mask & 4) != 0) {
                    edgeFrom.add(gateVanilla);
                    edgeTo.add(tailNode);
                }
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

        ModWaveScope[] laneScopes = null;
        if (attachLane) {
            ModTopologyWaveRuntime.SuperIsland[] lIslands = lanePrepared.islands();
            laneScopes = new ModWaveScope[ln];
            for (int li = 0; li < ln; li++) {
                ModTopologyWaveRuntime.SuperIsland liObj = lIslands[li];
                LongOpenHashSet lChunks = liObj.footprintChunks();
                int laneNode = flatBoundedCount + li;
                laneScopes[li] = new ModWaveScope(level, worldId, n + li, liObj.adaptiveFootprintKey(),
                    liObj.primaryCircuitGroup(), ModDomain.Kind.BLOCK_ENTITY, liObj.primaryTier(),
                    gameTime, lChunks, claimBoard);
                if (overlapsAny(lChunks, parallelEntityChunks)) {
                    edgeFrom.add(gatePar);
                    edgeTo.add(laneNode);
                }
                if (overlapsAny(lChunks, hostSerialEntityChunks)) {
                    edgeFrom.add(gateHost);
                    edgeTo.add(laneNode);
                }
                if (overlapsAny(lChunks, vanillaBe)) {
                    edgeFrom.add(gateVanilla);
                    edgeTo.add(laneNode);
                }
                IntOpenHashSet touchedBounded = null;
                var lIt = lChunks.iterator();
                while (lIt.hasNext()) {
                    long lChunk = lIt.nextLong();
                    int lcx = ChunkPos.getX(lChunk);
                    int lcz = ChunkPos.getZ(lChunk);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int bOwner = prepared.ownerIslandOf(ChunkPos.asLong(lcx + dx, lcz + dz));
                            if (bOwner >= 0) {
                                if (touchedBounded == null) {
                                    touchedBounded = new IntOpenHashSet(4);
                                }
                                if (touchedBounded.add(bOwner)) {
                                    int bShards = prepared.chunkDagShardCount(bOwner);
                                    if (bShards == 0) {
                                        edgeFrom.add(islandNodeBase[bOwner]);
                                        edgeTo.add(laneNode);
                                    } else if (islandTailNode[bOwner] >= 0) {
                                        edgeFrom.add(islandTailNode[bOwner]);
                                        edgeTo.add(laneNode);
                                    } else {
                                        int bBase = islandNodeBase[bOwner];
                                        long[] bKeys = prepared.chunkDagKeys(bOwner);
                                        for (int u = 0; u < bShards; u++) {
                                            if (chunkWithinRadius(bKeys[u], lChunks, 2)) {
                                                edgeFrom.add(bBase + u);
                                                edgeTo.add(laneNode);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        FlatDagScheduler.Graph graph = FlatDagScheduler.Graph.buildWithGates(
            totalNodes, edgeFrom.elements(), edgeTo.elements(), edgeFrom.size(),
            new int[]{gatePar, gateHost, gateVanilla});
        PreLaunchedBeDag dag = new PreLaunchedBeDag(worldId, reg.cacheToken, prepared,
            reg.epochSupplier, reg.compatEpoch, scopes, chunkChildScopes, chunkIslandCostAccum,
            nodeIsland, nodeShard, flatBoundedCount, pool,
            attachLane ? lanePrepared : null, laneScopes, graph, gatePar, gateHost, gateVanilla);
        PreLaunchedBeDag prev = ACTIVE_DAGS.put(worldId, dag);
        if (prev != null) {
            prev.drainLaunchedOnlyOnHost();
        }
        DAG_LAUNCHES.incrementAndGet();
        DAG_TIER_A_ISLANDS.addAndGet(aCount);
        DAG_TIER_B_ISLANDS.addAndGet(bCount);
        return dag;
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
        java.util.Set<Runnable> executed = java.util.Collections.newSetFromMap(
            new java.util.IdentityHashMap<>(64));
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

    public static long dagLaunches() {
        return DAG_LAUNCHES.get();
    }

    public static long tierAIslandsLaunched() {
        return DAG_TIER_A_ISLANDS.get();
    }

    public static long tierBIslandsLaunched() {
        return DAG_TIER_B_ISLANDS.get();
    }

    private static boolean chunkHaloOverlaps(long chunkKey, LongOpenHashSet set) {
        return chunkWithinRadius(chunkKey, set, 1);
    }

    private static boolean chunkWithinRadius(long chunkKey, LongOpenHashSet set, int radius) {
        if (set == null || set.isEmpty()) {
            return false;
        }
        int cx = ChunkPos.getX(chunkKey);
        int cz = ChunkPos.getZ(chunkKey);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (set.contains(ChunkPos.asLong(cx + dx, cz + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean overlapsAny(LongOpenHashSet a, LongOpenHashSet b) {
        if (a == null || a.isEmpty() || b == null || b.isEmpty()) {
            return false;
        }
        LongOpenHashSet smaller = a.size() <= b.size() ? a : b;
        LongOpenHashSet larger = smaller == a ? b : a;
        LongIterator it = smaller.iterator();
        while (it.hasNext()) {
            if (larger.contains(it.nextLong())) {
                return true;
            }
        }
        return false;
    }
}
