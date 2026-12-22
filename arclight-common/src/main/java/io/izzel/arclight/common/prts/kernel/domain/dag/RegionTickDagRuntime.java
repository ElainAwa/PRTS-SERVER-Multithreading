/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.dag;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.AdaptiveFootprintRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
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
        private volatile AtomicLong tierBDeque;
        private volatile AtomicInteger tierBRemaining;
        private volatile CompletableFuture<Void> tierBDone;
        private volatile boolean tierBLaunched;
        private boolean consumed;

        PreLaunchedBeDag(String worldId, Object cacheToken,
                         ModTopologyWaveRuntime.PreparedWave prepared,
                         LongSupplier epochSupplier, long expectedEpoch,
                         int[] tierAIndices, int tierACount,
                         int[] tierBIndices, int tierBCount,
                         int[] tierCIndices, int tierCCount,
                         ModWaveScope[] scopes, WorkerPool pool) {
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
            this.pool = pool;
            this.tierADeque = new AtomicLong(tierACount & 0xFFFFFFFFL);
            this.tierARemaining = new AtomicInteger(tierACount);
            this.tierADone = tierACount == 0 ? CompletableFuture.completedFuture(null) : new CompletableFuture<>();
        }

        void startTierA() {
            int count = (int) (tierADeque.get() & 0xFFFFFFFFL);
            if (count <= 0) {
                return;
            }
            submitSlice(tierAIndices, tierADeque, tierARemaining, tierADone, count);
        }

        /** Releases Tier-B BE islands (disjoint from host-serial entities and vanilla BEs) once
         * parallel entities complete, overlapping BE execution with host-serial entity flush. */
        public void releaseTierBAfterParallelEntities() {
            if (tierBLaunched || tierBCount <= 0) {
                return;
            }
            tierBLaunched = true;
            if (epochSupplier.getAsLong() != expectedEpoch || !pool.accepting()) {
                return;
            }
            AtomicLong deque = new AtomicLong(tierBCount & 0xFFFFFFFFL);
            AtomicInteger rem = new AtomicInteger(tierBCount);
            CompletableFuture<Void> done = new CompletableFuture<>();
            this.tierBDeque = deque;
            this.tierBRemaining = rem;
            this.tierBDone = done;
            submitSlice(tierBIndices, deque, rem, done, tierBCount);
        }

        private void submitSlice(int[] indices, AtomicLong deque, AtomicInteger remaining,
                                 CompletableFuture<Void> done, int count) {
            int workers = Math.min(count, Math.max(1, pool.count()));
            int submitted = 0;
            for (int w = 0; w < workers; w++) {
                WorkerPool.GenericHandle h = pool.submitGeneric(ignored -> {
                    int slot;
                    while ((slot = claimHead(deque)) >= 0) {
                        int idx = indices[slot];
                        runOneIsland(idx, remaining, done);
                    }
                }, NO_CANCEL);
                if (h != null) {
                    submitted++;
                }
            }
            if (submitted == 0) {
                int slot;
                while ((slot = claimHead(deque)) >= 0) {
                    runOneIsland(indices[slot], remaining, done);
                }
            }
        }

        private void runOneIsland(int idx, AtomicInteger remaining, CompletableFuture<Void> done) {
            long t0 = System.nanoTime();
            try {
                ModTopologyWaveRuntime.executeIslandOnCurrentThread(worldId, islands[idx], scopes[idx]);
            } finally {
                prepared.recordIslandCostExternal(idx, System.nanoTime() - t0);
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
                            ModTopologyWaveRuntime.executeIslandOnCurrentThread(worldId, islands[idx], scopes[idx]);
                        } finally {
                            prepared.recordIslandCostExternal(idx, System.nanoTime() - t0);
                        }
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
            prepared.refreshOrderExternal(worldId, ModDomain.Kind.BLOCK_ENTITY);
            flushAllScopes();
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
            LongOpenHashSet dedupe = comparatorIslands > 1 ? new LongOpenHashSet(16) : null;
            for (int i = 0; i < n; i++) {
                scopes[i].flushOnHost(dedupe);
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
        if (worldId == null || cacheToken == null || boundedWave == null
                || !boundedWave.allMutexFree() || boundedWave.islandCount() < 2) {
            if (worldId != null) {
                REGISTERED_BE.remove(worldId);
            }
            return;
        }
        REGISTERED_BE.put(worldId, new RegisteredBeWave(cacheToken, boundedWave, vanillaBeChunks,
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
        long gameTime = level != null ? level.getGameTime() : 0L;
        ModWaveScope.WaveClaimBoard claimBoard =
            new ModWaveScope.WaveClaimBoard(worldId, prepared.declaredOwnerMap());
        ModWaveScope[] scopes = new ModWaveScope[n];
        for (int i = 0; i < n; i++) {
            ModTopologyWaveRuntime.SuperIsland island = islands[i];
            scopes[i] = new ModWaveScope(level, worldId, i, island.primaryFootprintKey(),
                island.primaryCircuitGroup(), ModDomain.Kind.BLOCK_ENTITY, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
        }
        PreLaunchedBeDag dag = new PreLaunchedBeDag(worldId, reg.cacheToken, prepared,
            reg.epochSupplier, reg.compatEpoch, tierA, aCount, tierB, bCount, tierC, cCount,
            scopes, pool);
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
