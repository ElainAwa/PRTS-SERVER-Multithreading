/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.dag;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.AdaptiveFootprintRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModLaneCoordinator;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyRuleRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Region-level intra-tick DAG scheduler that eliminates the global entity-to-block-entity wave
 * barrier. Cached mutex-free mod BE islands whose chunk footprints do not overlap active entities
 * launch concurrently with the entity wave (Tier A); islands overlapping only parallel entities
 * release immediately once parallel entities finish (Tier B); islands overlapping host-serial
 * entities or vanilla BEs remain for the BE phase (Tier C). */
public final class RegionTickDagRuntime {

    public static final String DAG_ENABLED_PROPERTY = "arclight.prts.regionTickDag";

    private static final GenericCancel NO_CANCEL = new GenericCancel() {
        @Override
        public boolean cancelled() {
            return false;
        }

        @Override
        public boolean cancel() {
            return false;
        }
    };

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
            return boundedWave != null && boundedWave.allMutexFree() && boundedWave.islandCount() >= 2
                && epochSupplier.getAsLong() == compatEpoch
                && ModTopologyRuleRegistry.version() == ruleVer
                && ModCircuitBreaker.version() == circuitVer
                && AdaptiveFootprintRegistry.version() == adaptiveVer;
        }
    }

    /** Live handle for BE islands pre-launched during the entity phase of one world tick. */
    public static final class PreLaunchedBeDag {
        private final String worldId;
        private final Object cacheToken;
        private final ModTopologyWaveRuntime.PreparedWave prepared;
        private final LongSupplier epochSupplier;
        private final long expectedEpoch;
        private final int[] tierBIndices;
        private final int tierBCount;
        private final int[] tierCIndices;
        private final int tierCCount;
        private final ModWaveScope[] scopes;
        private final ModTopologyWaveRuntime.SuperIsland[] islands;
        private final AtomicLong tierADeque;
        private final int[] tierAIndices;
        private final AtomicInteger tierARemaining;
        private final CompletableFuture<Void> tierADone;
        private final WorkerPool pool;
        private final ModTopologyWaveRuntime.PreparedWave lanePrepared;
        private final ModTopologyWaveRuntime.SuperIsland[] laneIslands;
        private final ModWaveScope[] laneScopes;
        private final int[][] boundedToLaneDeps;
        private final boolean[] laneHitsParEntity;
        private final boolean[] laneHitsHostOrVanilla;
        private final AtomicInteger[] lanePendingDeps;
        private final AtomicInteger laneRemaining;
        private final CompletableFuture<Void> laneDone;
        private final java.util.concurrent.ConcurrentLinkedQueue<ModTopologyWaveRuntime.SuperIsland> laneRejected;
        private final boolean[] laneLaunchedFlags;
        private final java.util.concurrent.atomic.AtomicBoolean[] laneExecutedFlags;
        private final java.util.concurrent.atomic.AtomicBoolean[] boundedExecutedFlags;
        private volatile AtomicLong tierBDeque;
        private volatile AtomicInteger tierBRemaining;
        private volatile CompletableFuture<Void> tierBDone;
        private volatile boolean tierBLaunched;
        private volatile boolean laneWaveActive;
        private boolean consumed;

        PreLaunchedBeDag(String worldId, Object cacheToken,
                         ModTopologyWaveRuntime.PreparedWave prepared,
                         LongSupplier epochSupplier, long expectedEpoch,
                         int[] tierAIndices, int tierACount,
                         int[] tierBIndices, int tierBCount,
                         int[] tierCIndices, int tierCCount,
                         ModWaveScope[] scopes, WorkerPool pool,
                         ModTopologyWaveRuntime.PreparedWave lanePrepared,
                         ModWaveScope[] laneScopes,
                         int[][] boundedToLaneDeps,
                         boolean[] laneHitsParEntity,
                         boolean[] laneHitsHostOrVanilla,
                         int[] initialLaneDeps) {
            this.worldId = worldId;
            this.cacheToken = cacheToken;
            this.prepared = prepared;
            this.epochSupplier = epochSupplier;
            this.expectedEpoch = expectedEpoch;
            this.tierAIndices = tierAIndices;
            this.tierBIndices = tierBIndices;
            this.tierBCount = tierBCount;
            this.tierCIndices = tierCIndices;
            this.tierCCount = tierCCount;
            this.scopes = scopes;
            this.islands = prepared.islands();
            this.boundedExecutedFlags = new java.util.concurrent.atomic.AtomicBoolean[this.islands.length];
            for (int i = 0; i < this.islands.length; i++) {
                this.boundedExecutedFlags[i] = new java.util.concurrent.atomic.AtomicBoolean();
            }
            this.pool = pool;
            this.tierADeque = new AtomicLong(tierACount & 0xFFFFFFFFL);
            this.tierARemaining = new AtomicInteger(tierACount);
            this.tierADone = tierACount == 0 ? CompletableFuture.completedFuture(null) : new CompletableFuture<>();
            this.lanePrepared = lanePrepared;
            if (lanePrepared != null && laneScopes != null && initialLaneDeps != null) {
                this.laneIslands = lanePrepared.islands();
                this.laneScopes = laneScopes;
                this.boundedToLaneDeps = boundedToLaneDeps;
                this.laneHitsParEntity = laneHitsParEntity;
                this.laneHitsHostOrVanilla = laneHitsHostOrVanilla;
                int ln = this.laneIslands.length;
                this.lanePendingDeps = new AtomicInteger[ln];
                for (int i = 0; i < ln; i++) {
                    this.lanePendingDeps[i] = new AtomicInteger(initialLaneDeps[i]);
                }
                this.laneRemaining = new AtomicInteger(ln);
                this.laneDone = ln == 0 ? CompletableFuture.completedFuture(null) : new CompletableFuture<>();
                this.laneRejected = new java.util.concurrent.ConcurrentLinkedQueue<>();
                this.laneLaunchedFlags = new boolean[ln];
                this.laneExecutedFlags = new java.util.concurrent.atomic.AtomicBoolean[ln];
                for (int i = 0; i < ln; i++) {
                    this.laneExecutedFlags[i] = new java.util.concurrent.atomic.AtomicBoolean();
                }
                this.laneWaveActive = ln > 0;
            } else {
                this.laneIslands = null;
                this.laneScopes = null;
                this.boundedToLaneDeps = null;
                this.laneHitsParEntity = null;
                this.laneHitsHostOrVanilla = null;
                this.lanePendingDeps = null;
                this.laneRemaining = null;
                this.laneDone = CompletableFuture.completedFuture(null);
                this.laneRejected = null;
                this.laneLaunchedFlags = null;
                this.laneExecutedFlags = null;
            }
        }

        public boolean laneWaveExecuted() {
            return laneWaveActive;
        }

        void startTierA() {
            int count = (int) (tierADeque.get() & 0xFFFFFFFFL);
            if (count > 0) {
                submitSlice(tierAIndices, tierADeque, tierARemaining, tierADone, count);
            }
            if (lanePendingDeps != null) {
                for (int i = 0; i < lanePendingDeps.length; i++) {
                    if (lanePendingDeps[i].get() == 0) {
                        submitLaneIsland(i);
                    }
                }
            }
        }

        /** Releases Tier-B BE islands (disjoint from host-serial entities and vanilla BEs) once
         * parallel entities complete, overlapping BE execution with host-serial entity flush. */
        public void releaseTierBAfterParallelEntities() {
            if (tierBLaunched) {
                return;
            }
            tierBLaunched = true;
            if (epochSupplier.getAsLong() != expectedEpoch || !pool.accepting()) {
                return;
            }
            if (tierBCount > 0) {
                AtomicLong deque = new AtomicLong(tierBCount & 0xFFFFFFFFL);
                AtomicInteger rem = new AtomicInteger(tierBCount);
                CompletableFuture<Void> done = new CompletableFuture<>();
                this.tierBDeque = deque;
                this.tierBRemaining = rem;
                this.tierBDone = done;
                submitSlice(tierBIndices, deque, rem, done, tierBCount);
            }
            if (laneHitsParEntity != null) {
                for (int i = 0; i < laneHitsParEntity.length; i++) {
                    if (laneHitsParEntity[i] && lanePendingDeps[i].decrementAndGet() == 0) {
                        submitLaneIsland(i);
                    }
                }
            }
        }

        private void submitLaneIsland(int laneIdx) {
            synchronized (laneLaunchedFlags) {
                if (laneLaunchedFlags[laneIdx]) {
                    return;
                }
                laneLaunchedFlags[laneIdx] = true;
            }
            laneExecutedFlags[laneIdx].set(true);
            ModTopologyWaveRuntime.SuperIsland island = laneIslands[laneIdx];
            ModWaveScope scope = laneScopes[laneIdx];
            final long[] startRef = new long[1];
            Runnable onComplete = () -> {
                if (startRef[0] != 0L) {
                    lanePrepared.recordIslandCostExternal(laneIdx, System.nanoTime() - startRef[0]);
                }
                if (laneRemaining.decrementAndGet() == 0) {
                    laneDone.complete(null);
                }
            };
            String[] mutexes = island.processMutexKeys();
            boolean accepted;
            if (mutexes.length > 0) {
                accepted = ModLaneCoordinator.submitExclusive(pool, mutexes, () -> {
                    startRef[0] = System.nanoTime();
                    ModTopologyWaveRuntime.executeIslandOnCurrentThread(worldId, island, scope);
                }, onComplete);
            } else {
                accepted = pool.submitGeneric(ignored -> {
                    startRef[0] = System.nanoTime();
                    try {
                        ModTopologyWaveRuntime.executeIslandOnCurrentThread(worldId, island, scope);
                    } finally {
                        onComplete.run();
                    }
                }, NO_CANCEL) != null;
            }
            if (!accepted) {
                laneRejected.add(island);
                onComplete.run();
            }
        }

        private void submitSlice(int[] indices, AtomicLong deque, AtomicInteger remaining,
                                 CompletableFuture<Void> done, int count) {
            int workers = Math.min(count, Math.max(1, pool.count()));
            int submitted = pool.submitGenericFanout(workers, ignored -> {
                int slot;
                while ((slot = claimHead(deque)) >= 0) {
                    int idx = indices[slot];
                    runOneIsland(idx, remaining, done);
                }
            }, NO_CANCEL);
            if (submitted == 0) {
                int slot;
                while ((slot = claimHead(deque)) >= 0) {
                    runOneIsland(indices[slot], remaining, done);
                }
            }
        }

        private void runOneIsland(int idx, AtomicInteger remaining, CompletableFuture<Void> done) {
            boundedExecutedFlags[idx].set(true);
            long t0 = System.nanoTime();
            try {
                ModTopologyWaveRuntime.executePreparedIslandOnCurrentThread(worldId, prepared, idx, scopes[idx]);
            } finally {
                prepared.recordIslandCostExternal(idx, System.nanoTime() - t0);
                if (boundedToLaneDeps != null) {
                    int[] deps = boundedToLaneDeps[idx];
                    if (deps != null) {
                        for (int i = 0; i < deps.length; i++) {
                            int laneIdx = deps[i];
                            if (lanePendingDeps[laneIdx].decrementAndGet() == 0) {
                                submitLaneIsland(laneIdx);
                            }
                        }
                    }
                }
                if (remaining.decrementAndGet() == 0) {
                    done.complete(null);
                }
            }
        }

        /** Steals one lightweight Tier-A or Tier-B BE island on the host thread while awaiting waves. */
        public boolean tryStealTailOnHost() {
            if (!tierADone.isDone()) {
                int slot = claimTail(tierADeque);
                if (slot >= 0) {
                    runOneIsland(tierAIndices[slot], tierARemaining, tierADone);
                    return true;
                }
            }
            CompletableFuture<Void> bDone = this.tierBDone;
            AtomicLong bDeque = this.tierBDeque;
            if (bDone != null && bDeque != null && !bDone.isDone()) {
                int slot = claimTail(bDeque);
                if (slot >= 0) {
                    runOneIsland(tierBIndices[slot], tierBRemaining, bDone);
                    return true;
                }
            }
            return false;
        }

        public Object cacheToken() {
            return cacheToken;
        }

        public boolean matchesToken(Object token) {
            return token != null && token == this.cacheToken;
        }

        /** Finishes all pre-launched BE islands, runs remaining Tier-C (and unlaunched Tier-B)
         * islands, and flushes all ModWaveScopes deterministically on the host thread. */
        public void finishRemainingOnHost(ServerLevel level, Runnable hostOverlapWork) {
            if (consumed) {
                return;
            }
            consumed = true;
            boolean runTierBNow = !tierBLaunched || tierBDone == null;
            int remCount = tierCCount + (runTierBNow ? tierBCount : 0);
            int[] remIndices = null;
            AtomicLong remDeque = null;
            AtomicInteger remPending = null;
            CompletableFuture<Void> remDone = CompletableFuture.completedFuture(null);
            if (remCount > 0) {
                remIndices = new int[remCount];
                int p = 0;
                if (runTierBNow) {
                    System.arraycopy(tierBIndices, 0, remIndices, p, tierBCount);
                    p += tierBCount;
                }
                System.arraycopy(tierCIndices, 0, remIndices, p, tierCCount);
                if (remCount > 1 && pool.accepting() && pool.count() > 1) {
                    remDeque = new AtomicLong(remCount & 0xFFFFFFFFL);
                    remPending = new AtomicInteger(remCount);
                    remDone = new CompletableFuture<>();
                    submitSlice(remIndices, remDeque, remPending, remDone, remCount);
                } else {
                    for (int i = 0; i < remCount; i++) {
                        int idx = remIndices[i];
                        long t0 = System.nanoTime();
                        try {
                            ModTopologyWaveRuntime.executePreparedIslandOnCurrentThread(worldId, prepared, idx, scopes[idx]);
                        } finally {
                            prepared.recordIslandCostExternal(idx, System.nanoTime() - t0);
                            if (boundedToLaneDeps != null) {
                                int[] deps = boundedToLaneDeps[idx];
                                if (deps != null) {
                                    for (int j = 0; j < deps.length; j++) {
                                        int laneIdx = deps[j];
                                        if (lanePendingDeps[laneIdx].decrementAndGet() == 0) {
                                            submitLaneIsland(laneIdx);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (laneHitsParEntity != null && !tierBLaunched) {
                for (int i = 0; i < laneHitsParEntity.length; i++) {
                    if (laneHitsParEntity[i] && lanePendingDeps[i].decrementAndGet() == 0) {
                        submitLaneIsland(i);
                    }
                }
            }
            if (laneHitsHostOrVanilla != null) {
                for (int i = 0; i < laneHitsHostOrVanilla.length; i++) {
                    if (laneHitsHostOrVanilla[i] && lanePendingDeps[i].decrementAndGet() == 0) {
                        submitLaneIsland(i);
                    }
                }
            }
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            final int[] fRemIndices = remIndices;
            final AtomicLong fRemDeque = remDeque;
            final AtomicInteger fRemPending = remPending;
            final CompletableFuture<Void> fRemDone = remDone;
            java.util.function.BooleanSupplier stealAll = () -> {
                if (tryStealTailOnHost()) {
                    return true;
                }
                if (fRemDeque != null && !fRemDone.isDone()) {
                    int slot = claimTail(fRemDeque);
                    if (slot >= 0) {
                        runOneIsland(fRemIndices[slot], fRemPending, fRemDone);
                        return true;
                    }
                }
                return false;
            };
            ModTopologyWaveRuntime.awaitFutureCooperatively(tierADone, stealAll);
            CompletableFuture<Void> bDone = this.tierBDone;
            if (bDone != null) {
                ModTopologyWaveRuntime.awaitFutureCooperatively(bDone, stealAll);
            }
            ModTopologyWaveRuntime.awaitFutureCooperatively(fRemDone, stealAll);
            if (laneWaveActive) {
                ModTopologyWaveRuntime.awaitFutureCooperatively(laneDone, null);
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

        /** Returns true if at least one Tier-A/B or lane island was executed before draining. */
        boolean hadAnyExecutedWork() {
            for (int i = 0; i < boundedExecutedFlags.length; i++) {
                if (boundedExecutedFlags[i].get()) {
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

        /** Drains only already-launched islands when the BE cache token changed mid-tick. */
        public void drainLaunchedOnlyOnHost() {
            if (consumed) {
                return;
            }
            consumed = true;
            ModTopologyWaveRuntime.awaitFutureCooperatively(tierADone, this::tryStealTailOnHost);
            CompletableFuture<Void> bDone = this.tierBDone;
            if (bDone != null) {
                ModTopologyWaveRuntime.awaitFutureCooperatively(bDone, this::tryStealTailOnHost);
            }
            if (laneLaunchedFlags != null) {
                int unlaunched = 0;
                synchronized (laneLaunchedFlags) {
                    for (int i = 0; i < laneLaunchedFlags.length; i++) {
                        if (!laneLaunchedFlags[i]) {
                            laneLaunchedFlags[i] = true;
                            unlaunched++;
                        }
                    }
                }
                if (unlaunched > 0 && laneRemaining.addAndGet(-unlaunched) == 0) {
                    laneDone.complete(null);
                }
                ModTopologyWaveRuntime.awaitFutureCooperatively(laneDone, null);
                laneWaveActive = false;
            }
            flushAllScopes();
        }

        private void flushAllScopes() {
            int n = scopes.length;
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

    /** Registers a world's cached mutex-free BE wave so subsequent ticks can pre-launch disjoint
     * BE islands during the entity phase. */
    public static void registerCachedBeWave(String worldId, Object cacheToken,
                                            ModTopologyWaveRuntime.PreparedWave boundedWave,
                                            LongOpenHashSet vanillaBeChunks,
                                            LongSupplier epochSupplier, long compatEpoch,
                                            int ruleVer, long circuitVer, long adaptiveVer) {
        registerCachedBeWave(worldId, cacheToken, boundedWave, null, vanillaBeChunks,
            epochSupplier, compatEpoch, ruleVer, circuitVer, adaptiveVer);
    }

    /** Registers a world's cached mutex-free BE wave and optional overlapping lane wave so
     * subsequent ticks can pre-launch disjoint BE and lane islands during the entity phase. */
    public static void registerCachedBeWave(String worldId, Object cacheToken,
                                            ModTopologyWaveRuntime.PreparedWave boundedWave,
                                            ModTopologyWaveRuntime.PreparedWave laneWave,
                                            LongOpenHashSet vanillaBeChunks,
                                            LongSupplier epochSupplier, long compatEpoch,
                                            int ruleVer, long circuitVer, long adaptiveVer) {
        if (worldId == null || cacheToken == null || boundedWave == null
                || !boundedWave.allMutexFree() || boundedWave.islandCount() < 2) {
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

    /** Starts an intra-tick Entity->BE DAG for {@code worldId} when a valid cached BE wave exists.
     * Immediately launches Tier-A BE islands (disjoint from all active entities and vanilla BEs). */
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
        int[] tierA = new int[n];
        int[] tierB = new int[n];
        int[] tierC = new int[n];
        int aCount = 0;
        int bCount = 0;
        int cCount = 0;
        LongOpenHashSet vanillaBe = reg.vanillaBeChunks;
        for (int s = 0; s < n; s++) {
            int idx = order[s];
            LongOpenHashSet chunks = islands[idx].footprintChunks();
            boolean hitsHostOrVanilla = overlapsAny(chunks, hostSerialEntityChunks)
                || overlapsAny(chunks, vanillaBe);
            if (hitsHostOrVanilla) {
                tierC[cCount++] = idx;
            } else if (overlapsAny(chunks, parallelEntityChunks)) {
                tierB[bCount++] = idx;
            } else {
                tierA[aCount++] = idx;
            }
        }
        if (aCount == 0 && bCount == 0) {
            return null;
        }
        ModTopologyWaveRuntime.PreparedWave lanePrepared = reg.laneWave;
        boolean attachLane = lanePrepared != null && lanePrepared.islandCount() >= 1;
        long gameTime = level != null ? level.getGameTime() : 0L;
        ModWaveScope.WaveClaimBoard claimBoard = attachLane
            ? new ModWaveScope.WaveClaimBoard(worldId, prepared.declaredOwnerMap(),
                lanePrepared.declaredOwnerMap(), n)
            : new ModWaveScope.WaveClaimBoard(worldId, prepared.declaredOwnerMap());
        ModWaveScope[] scopes = new ModWaveScope[n];
        for (int i = 0; i < n; i++) {
            ModTopologyWaveRuntime.SuperIsland island = islands[i];
            scopes[i] = new ModWaveScope(level, worldId, i, island.primaryFootprintKey(),
                island.primaryCircuitGroup(), ModDomain.Kind.BLOCK_ENTITY, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
        }
        ModWaveScope[] laneScopes = null;
        int[][] boundedToLaneDeps = null;
        boolean[] laneHitsParEntity = null;
        boolean[] laneHitsHostOrVanilla = null;
        int[] initialLaneDeps = null;
        if (attachLane) {
            ModTopologyWaveRuntime.SuperIsland[] lIslands = lanePrepared.islands();
            int ln = lIslands.length;
            laneScopes = new ModWaveScope[ln];
            laneHitsParEntity = new boolean[ln];
            laneHitsHostOrVanilla = new boolean[ln];
            initialLaneDeps = new int[ln];
            @SuppressWarnings("unchecked")
            java.util.List<Integer>[] depLists = new java.util.List[n];
            for (int li = 0; li < ln; li++) {
                ModTopologyWaveRuntime.SuperIsland liObj = lIslands[li];
                LongOpenHashSet lChunks = liObj.footprintChunks();
                laneScopes[li] = new ModWaveScope(level, worldId, n + li, liObj.primaryFootprintKey(),
                    liObj.primaryCircuitGroup(), ModDomain.Kind.BLOCK_ENTITY, liObj.primaryTier(),
                    gameTime, lChunks, claimBoard);
                int deps = 0;
                if (overlapsAny(lChunks, hostSerialEntityChunks) || overlapsAny(lChunks, vanillaBe)) {
                    laneHitsHostOrVanilla[li] = true;
                    deps++;
                }
                if (overlapsAny(lChunks, parallelEntityChunks)) {
                    laneHitsParEntity[li] = true;
                    deps++;
                }
                it.unimi.dsi.fastutil.ints.IntOpenHashSet touchedBounded = null;
                var lIt = lChunks.iterator();
                while (lIt.hasNext()) {
                    long lChunk = lIt.nextLong();
                    int lcx = net.minecraft.world.level.ChunkPos.getX(lChunk);
                    int lcz = net.minecraft.world.level.ChunkPos.getZ(lChunk);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int bOwner = prepared.ownerIslandOf(
                                net.minecraft.world.level.ChunkPos.asLong(lcx + dx, lcz + dz));
                            if (bOwner >= 0) {
                                if (touchedBounded == null) {
                                    touchedBounded = new it.unimi.dsi.fastutil.ints.IntOpenHashSet(4);
                                }
                                if (touchedBounded.add(bOwner)) {
                                    deps++;
                                    if (depLists[bOwner] == null) {
                                        depLists[bOwner] = new java.util.ArrayList<>(2);
                                    }
                                    depLists[bOwner].add(li);
                                }
                            }
                        }
                    }
                }
                initialLaneDeps[li] = deps;
            }
            boundedToLaneDeps = new int[n][];
            for (int b = 0; b < n; b++) {
                if (depLists[b] != null) {
                    int sz = depLists[b].size();
                    int[] arr = new int[sz];
                    for (int k = 0; k < sz; k++) {
                        arr[k] = depLists[b].get(k);
                    }
                    boundedToLaneDeps[b] = arr;
                }
            }
        }
        PreLaunchedBeDag dag = new PreLaunchedBeDag(worldId, reg.cacheToken, prepared,
            reg.epochSupplier, reg.compatEpoch, tierA, aCount, tierB, bCount, tierC, cCount,
            scopes, pool, attachLane ? lanePrepared : null, laneScopes, boundedToLaneDeps,
            laneHitsParEntity, laneHitsHostOrVanilla, initialLaneDeps);
        PreLaunchedBeDag prev = ACTIVE_DAGS.put(worldId, dag);
        if (prev != null) {
            prev.drainLaunchedOnlyOnHost();
        }
        DAG_LAUNCHES.incrementAndGet();
        DAG_TIER_A_ISLANDS.addAndGet(aCount);
        DAG_TIER_B_ISLANDS.addAndGet(bCount);
        dag.startTierA();
        return dag;
    }

    /** Returns the currently active pre-launched BE DAG for {@code worldId} without consuming it. */
    public static PreLaunchedBeDag peekActiveBeDag(String worldId) {
        return worldId != null ? ACTIVE_DAGS.get(worldId) : null;
    }

    /** Consumes the active pre-launched BE DAG for {@code worldId} if its token matches {@code cacheToken};
     * drains any stale DAG otherwise so no pre-launched work ever outlives its tick. */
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
        for (int i = 0; i < dag.boundedExecutedFlags.length; i++) {
            if (dag.boundedExecutedFlags[i].get()) {
                var units = dag.islands[i].units();
                for (int u = 0, un = units.size(); u < un; u++) {
                    executed.add(units.get(u).action());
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

    private static int claimHead(AtomicLong deque) {
        while (true) {
            long cur = deque.get();
            int head = (int) (cur >>> 32);
            int tail = (int) cur;
            if (head >= tail) {
                return -1;
            }
            long next = (((long) (head + 1)) << 32) | (tail & 0xFFFFFFFFL);
            if (deque.compareAndSet(cur, next)) {
                return head;
            }
        }
    }

    private static int claimTail(AtomicLong deque) {
        while (true) {
            long cur = deque.get();
            int head = (int) (cur >>> 32);
            int tail = (int) cur;
            if (head >= tail) {
                return -1;
            }
            int nextTail = tail - 1;
            if (nextTail == 0 && head == 0 && tail > 1) {
                return -1;
            }
            long next = (((long) head) << 32) | (nextTail & 0xFFFFFFFFL);
            if (deque.compareAndSet(cur, next)) {
                return nextTail;
            }
        }
    }
}
