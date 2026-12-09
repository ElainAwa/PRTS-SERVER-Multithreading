/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.tick;

import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.mod.util.ArclightCaptures;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerRandomContext;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import io.izzel.arclight.common.prts.kernel.random.SharedStream;
import io.izzel.arclight.common.prts.kernel.random.StreamKey;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FungusBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.redstone.CollectingNeighborUpdater;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;

/** Production parallel runtime for scheduled block/fluid ticks and deterministic chunk random ticks.
 * Spatially disjoint chunk islands execute on the shared {@link WorkerPool} while preserving exact
 * intra-island causal order, cross-domain {@link SharedBlockMutex} isolation, and deterministic
 * server-thread flush of deferred schedules, broadcasts, and navigation invalidations. */
public final class TickParallelRuntime {

    /** Bridge implemented by the ServerLevel tick mixin for rare weather/navigation host actions. */
    public interface TickLevelBridge {
        void prts$tickThunder(LevelChunk chunk);

        void prts$recomputeNavigations(BlockPos pos);
    }

    /** Bridge implemented by the CollectingNeighborUpdater mixin to mark worker-local instances. */
    public interface WorkerNeighborUpdaterBridge {
        void prts$markWorkerLocal();
    }

    /** Bridge implemented by the LevelTicks mixin to associate a queue with its owning ServerLevel. */
    public interface LevelTicksOwnerBridge {
        void prts$bindOwner(ServerLevel level, boolean fluid);
    }

    /** Deferred schedule captured during parallel island execution for deterministic post-wave flush. */
    public record DeferredSchedule<T>(LevelTicks<T> queue, ScheduledTick<T> tick) {
    }

    /** Per-island execution scope bound on a kernel worker thread while ticking an owned chunk island. */
    public static final class Scope {
        final ServerLevel level;
        final SharedBlockMutex.Owner owner;
        final LongOpenHashSet ownedChunks;
        final List<ScheduledTick<?>> islandTicks;
        final LevelTicks<?> activeTicksQueue;
        int currentTickIndex;
        CollectingNeighborUpdater localNeighborUpdater;
        List<DeferredSchedule<?>> deferredSchedules;
        List<Runnable> deferredPostActions;
        List<BlockPos> deferredNavInvalidations;

        Scope(ServerLevel level, SharedBlockMutex.Owner owner, LongOpenHashSet ownedChunks,
              LevelTicks<?> activeTicksQueue, List<ScheduledTick<?>> islandTicks) {
            this.level = level;
            this.owner = owner;
            this.ownedChunks = ownedChunks;
            this.activeTicksQueue = activeTicksQueue;
            this.islandTicks = islandTicks;
        }

        public boolean ownsChunk(Level target, BlockPos pos) {
            if (target != this.level || pos == null) {
                return false;
            }
            return this.ownedChunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        }

        public <T> void deferSchedule(LevelTicks<T> queue, ScheduledTick<T> tick) {
            if (this.deferredSchedules == null) {
                this.deferredSchedules = new ArrayList<>(4);
            }
            this.deferredSchedules.add(new DeferredSchedule<>(queue, tick));
        }

        public <T> boolean hasDeferredSchedule(LevelTicks<T> queue, BlockPos pos, T type) {
            if (this.deferredSchedules == null) {
                return false;
            }
            for (int i = 0, n = this.deferredSchedules.size(); i < n; i++) {
                DeferredSchedule<?> ds = this.deferredSchedules.get(i);
                if (ds.queue() == queue && ds.tick().type() == type && ds.tick().pos().equals(pos)) {
                    return true;
                }
            }
            return false;
        }

        public <T> boolean willTickRemaining(LevelTicks<T> queue, BlockPos pos, T type) {
            if (queue != this.activeTicksQueue || this.islandTicks == null) {
                return false;
            }
            for (int i = this.currentTickIndex + 1, n = this.islandTicks.size(); i < n; i++) {
                ScheduledTick<?> candidate = this.islandTicks.get(i);
                if (candidate.type() == type && candidate.pos().equals(pos)) {
                    return true;
                }
            }
            return false;
        }

        public void deferPostAction(Runnable action) {
            if (this.deferredPostActions == null) {
                this.deferredPostActions = new ArrayList<>(4);
            }
            this.deferredPostActions.add(action);
        }

        public void deferNavInvalidation(BlockPos pos) {
            if (this.deferredNavInvalidations == null) {
                this.deferredNavInvalidations = new ArrayList<>(2);
            }
            this.deferredNavInvalidations.add(pos.immutable());
        }

        CollectingNeighborUpdater neighborUpdater(int maxChained) {
            if (this.localNeighborUpdater == null) {
                CollectingNeighborUpdater updater = new CollectingNeighborUpdater(this.level, maxChained);
                if (updater instanceof WorkerNeighborUpdaterBridge bridge) {
                    bridge.prts$markWorkerLocal();
                }
                this.localNeighborUpdater = updater;
            }
            return this.localNeighborUpdater;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        void flushOnServerThread() {
            if (this.deferredSchedules != null) {
                for (int i = 0, n = this.deferredSchedules.size(); i < n; i++) {
                    DeferredSchedule ds = this.deferredSchedules.get(i);
                    ScheduledTick t = ds.tick();
                    ScheduledTick ordered = new ScheduledTick(
                        t.type(), t.pos(), t.triggerTick(), t.priority(), this.level.nextSubTickCount());
                    ds.queue().schedule(ordered);
                }
                this.deferredSchedules.clear();
            }
            if (this.deferredPostActions != null) {
                for (int i = 0, n = this.deferredPostActions.size(); i < n; i++) {
                    this.deferredPostActions.get(i).run();
                }
                this.deferredPostActions.clear();
            }
            if (this.deferredNavInvalidations != null && this.level instanceof TickLevelBridge bridge) {
                for (int i = 0, n = this.deferredNavInvalidations.size(); i < n; i++) {
                    bridge.prts$recomputeNavigations(this.deferredNavInvalidations.get(i));
                }
                this.deferredNavInvalidations.clear();
            }
        }
    }

    /** Spatial island built by chunk union-find, preserving exact intra-island tick ordering. */
    public static final class Island<T> {
        public final int id;
        public final List<ScheduledTick<T>> ticks;
        public final LongOpenHashSet ownedChunks;
        final long seedKey;

        Island(int id, List<ScheduledTick<T>> ticks, LongOpenHashSet ownedChunks, long seedKey) {
            this.id = id;
            this.ticks = ticks;
            this.ownedChunks = ownedChunks;
            this.seedKey = seedKey;
        }
    }

    /** Per-tick random-tick collector opened during ServerChunkCache.tickChunks. */
    public static final class RandomTickBatch {
        final ServerLevel level;
        final List<LevelChunk> chunks = new ArrayList<>(128);
        int randomTickSpeed;

        RandomTickBatch(ServerLevel level) {
            this.level = level;
        }

        public void add(LevelChunk chunk, int speed) {
            this.chunks.add(chunk);
            this.randomTickSpeed = speed;
        }
    }

    private record RandomHit(int x, int y, int z, boolean blockTick, boolean fluidTick, boolean mainThreadOnly) {
    }

    private static final class ChunkSample {
        final LevelChunk chunk;
        boolean thunderHit;
        List<BlockPos> precipHits;
        List<RandomHit> parallelHits;
        List<RandomHit> mainThreadHits;

        ChunkSample(LevelChunk chunk) {
            this.chunk = chunk;
        }
    }

    private static final int MIN_PARALLEL_TICKS = 16;
    private static final int MIN_PARALLEL_RANDOM_CHUNKS = 32;
    private static final int ISLAND_MERGE_RADIUS = 3;
    private static final int RANDOM_TICK_COLORS = 16;
    private static final int MIN_COLOR_PARALLEL_CHUNKS = 4;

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

    private static final AtomicInteger NON_WORKER_SCOPES = new AtomicInteger();
    private static final ThreadLocal<Scope> FALLBACK_SCOPE = new ThreadLocal<>();
    private static final ThreadLocal<RandomTickBatch> ACTIVE_RANDOM_BATCH = new ThreadLocal<>();
    private static final ConcurrentHashMap<String, SharedBlockMutex> WORLD_MUTEXES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, ConcurrentHashMap<Long, SharedStream>> RANDOM_STREAMS =
        new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, RedstoneWavefront> WAVEFRONTS = new ConcurrentHashMap<>();

    private static final AtomicLong SCHEDULED_WAVES_PARALLEL = new AtomicLong();
    private static final AtomicLong SCHEDULED_ISLANDS_EXECUTED = new AtomicLong();
    private static final AtomicLong SCHEDULED_TICKS_EXECUTED = new AtomicLong();
    private static final AtomicLong RANDOM_BATCHES_PARALLEL = new AtomicLong();
    private static final AtomicLong RANDOM_HITS_PARALLEL = new AtomicLong();
    private static final AtomicLong HOST_BOUNDARY_ESCALATIONS = new AtomicLong();

    private TickParallelRuntime() {
    }

    /** Returns the active tick parallel scope on this thread, or null outside a parallel tick wave. */
    public static Scope current() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return (Scope) wt.tickParallelScope;
        }
        if (NON_WORKER_SCOPES.get() == 0) {
            return null;
        }
        return FALLBACK_SCOPE.get();
    }

    /** Whether the calling thread is inside a G5 parallel tick wave. */
    public static boolean active() {
        return current() != null;
    }

    /** Whether the active G5 worker owns the target chunk for direct block mutation. */
    public static boolean ownsChunkForWrite(Level level, BlockPos pos) {
        Scope scope = current();
        return scope != null && scope.ownsChunk(level, pos);
    }

    /** Records a cross-boundary escalation to the host thread. */
    public static void noteHostEscalation() {
        HOST_BOUNDARY_ESCALATIONS.incrementAndGet();
    }

    /** Returns the worker-local CollectingNeighborUpdater for the active scope. */
    public static CollectingNeighborUpdater workerNeighborUpdater(int maxChained) {
        Scope scope = current();
        return scope == null ? null : scope.neighborUpdater(maxChained);
    }

    /** Returns the shared per-world block mutex backing cross-domain exclusion. */
    public static SharedBlockMutex mutexFor(ServerLevel level) {
        String key = level == null ? "default" : level.dimension().location().toString();
        return WORLD_MUTEXES.computeIfAbsent(key, ignored -> new SharedBlockMutex());
    }

    /** Returns the wavefront tracker for a world dimension. */
    public static RedstoneWavefront wavefrontFor(ServerLevel level) {
        String key = level == null ? "default" : level.dimension().location().toString();
        return WAVEFRONTS.computeIfAbsent(key, ignored -> new RedstoneWavefront());
    }

    /** Partitions due ticks into spatially disjoint chunk islands using Union-Find over radius R.
     * Intra-island ordering is strictly preserved, and distinct islands are guaranteed to have
     * disjoint +/-1 chunk write halos and non-overlapping read zones. */
    public static <T> List<Island<T>> partitionIslands(List<ScheduledTick<T>> ticks, int mergeRadius) {
        int count = ticks.size();
        if (count == 0) {
            return List.of();
        }
        Long2IntOpenHashMap chunkToIdx = new Long2IntOpenHashMap(Math.min(count, 256));
        chunkToIdx.defaultReturnValue(-1);
        int[] tickChunkIdx = new int[count];
        long[] chunkKeys = new long[Math.min(count, 256)];
        int[] chunkXs = new int[chunkKeys.length];
        int[] chunkZs = new int[chunkKeys.length];
        int uniqueChunks = 0;

        for (int i = 0; i < count; i++) {
            BlockPos pos = ticks.get(i).pos();
            int cx = pos.getX() >> 4;
            int cz = pos.getZ() >> 4;
            long key = ChunkPos.asLong(cx, cz);
            int idx = chunkToIdx.get(key);
            if (idx < 0) {
                idx = uniqueChunks++;
                if (idx == chunkKeys.length) {
                    int nextCap = chunkKeys.length * 2;
                    chunkKeys = Arrays.copyOf(chunkKeys, nextCap);
                    chunkXs = Arrays.copyOf(chunkXs, nextCap);
                    chunkZs = Arrays.copyOf(chunkZs, nextCap);
                }
                chunkKeys[idx] = key;
                chunkXs[idx] = cx;
                chunkZs[idx] = cz;
                chunkToIdx.put(key, idx);
            }
            tickChunkIdx[i] = idx;
        }

        int[] parent = new int[uniqueChunks];
        for (int i = 0; i < uniqueChunks; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < uniqueChunks; i++) {
            int cx = chunkXs[i];
            int cz = chunkZs[i];
            for (int dx = -mergeRadius; dx <= mergeRadius; dx++) {
                for (int dz = -mergeRadius; dz <= mergeRadius; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    int neighbor = chunkToIdx.get(ChunkPos.asLong(cx + dx, cz + dz));
                    if (neighbor > i) {
                        union(parent, i, neighbor);
                    }
                }
            }
        }

        int[] rootToIsland = new int[uniqueChunks];
        Arrays.fill(rootToIsland, -1);
        List<List<ScheduledTick<T>>> groups = new ArrayList<>();
        List<LongOpenHashSet> ownedSets = new ArrayList<>();
        List<Long> seedKeys = new ArrayList<>();

        for (int i = 0; i < count; i++) {
            int cIdx = tickChunkIdx[i];
            int root = find(parent, cIdx);
            int islandIdx = rootToIsland[root];
            if (islandIdx < 0) {
                islandIdx = groups.size();
                rootToIsland[root] = islandIdx;
                groups.add(new ArrayList<>(8));
                ownedSets.add(new LongOpenHashSet(16));
                seedKeys.add(chunkKeys[cIdx]);
            }
            groups.get(islandIdx).add(ticks.get(i));
            int cx = chunkXs[cIdx];
            int cz = chunkZs[cIdx];
            LongOpenHashSet owned = ownedSets.get(islandIdx);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    owned.add(ChunkPos.asLong(cx + dx, cz + dz));
                }
            }
        }

        List<Island<T>> islands = new ArrayList<>(groups.size());
        for (int i = 0; i < groups.size(); i++) {
            islands.add(new Island<>(i, groups.get(i), ownedSets.get(i), seedKeys.get(i)));
        }
        return islands;
    }

    private static int find(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            parent[rb] = ra;
        }
    }

    /** Executes collected LevelTicks across spatially disjoint islands on the shared WorkerPool.
     * Returns true when this runtime handled execution; false leaves vanilla sequential execution. */
    @SuppressWarnings("unchecked")
    public static <T> boolean runScheduledTickWave(ServerLevel level, LevelTicks<T> ownerTicks,
                                                   boolean fluid, Queue<ScheduledTick<T>> toRunThisTick,
                                                   List<ScheduledTick<T>> alreadyRunThisTick,
                                                   Set<ScheduledTick<?>> toRunThisTickSet,
                                                   BiConsumer<BlockPos, T> ticker) {
        if (!KernelSettings.entityParallel() || level == null || active()) {
            return false;
        }
        int total = toRunThisTick.size();
        if (total < MIN_PARALLEL_TICKS) {
            return false;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() <= 1) {
            return false;
        }

        List<ScheduledTick<T>> drained = new ArrayList<>(total);
        ScheduledTick<T> polled;
        while ((polled = toRunThisTick.poll()) != null) {
            drained.add(polled);
        }
        if (!toRunThisTickSet.isEmpty()) {
            toRunThisTickSet.clear();
        }
        alreadyRunThisTick.addAll(drained);

        List<Island<T>> islands = partitionIslands(drained, ISLAND_MERGE_RADIUS);
        if (islands.size() <= 1) {
            for (int i = 0, n = drained.size(); i < n; i++) {
                ScheduledTick<T> t = drained.get(i);
                ticker.accept(t.pos(), t.type());
            }
            return true;
        }

        int islandCount = islands.size();
        Scope[] scopes = new Scope[islandCount];
        Throwable[] failures = new Throwable[islandCount];
        for (int i = 0; i < islandCount; i++) {
            Island<T> island = islands.get(i);
            scopes[i] = new Scope(level, SharedBlockMutex.Owner.REDSTONE, island.ownedChunks,
                ownerTicks, (List<ScheduledTick<?>>) (List<?>) island.ticks);
        }

        String worldId = level.dimension().location().toString();
        String business = fluid ? "fluid_tick" : "block_tick";
        AtomicInteger cursor = new AtomicInteger(0);
        int workers = Math.min(pool.count(), islandCount);
        List<CompletableFuture<Void>> futures = new ArrayList<>(workers);
        for (int w = 0; w < workers; w++) {
            WorkerPool.GenericHandle h = pool.submitGeneric(ignored -> {
                int idx;
                while ((idx = cursor.getAndAdd(1)) < islandCount) {
                    runIslandOnWorker(level, worldId, business, islands.get(idx), scopes[idx],
                        ticker, failures, idx);
                }
            }, NO_CANCEL);
            if (h != null) {
                futures.add(h.future());
            }
        }
        if (futures.isEmpty()) {
            for (int i = 0, n = drained.size(); i < n; i++) {
                ScheduledTick<T> t = drained.get(i);
                ticker.accept(t.pos(), t.type());
            }
            return true;
        }

        pumpHostUntilDone(futures);

        for (int i = 0; i < islandCount; i++) {
            scopes[i].flushOnServerThread();
        }
        SCHEDULED_WAVES_PARALLEL.incrementAndGet();
        SCHEDULED_ISLANDS_EXECUTED.addAndGet(islandCount);
        SCHEDULED_TICKS_EXECUTED.addAndGet(total);

        for (int i = 0; i < islandCount; i++) {
            if (failures[i] != null) {
                rethrow(failures[i]);
            }
        }
        return true;
    }

    private static <T> void runIslandOnWorker(ServerLevel level, String worldId, String business,
                                              Island<T> island, Scope scope,
                                              BiConsumer<BlockPos, T> ticker,
                                              Throwable[] failures, int index) {
        WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        Scope priorScope = bind(scope);
        boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease("tick-island:" + island.id);
        OwnerBodyMarker.enter();
        if (wt != null) {
            wt.chunkDemandActive = true;
        }
        OwnerRandomContext.enter(level, business, island.seedKey);
        try {
            List<ScheduledTick<T>> list = island.ticks;
            for (int i = 0, n = list.size(); i < n; i++) {
                scope.currentTickIndex = i;
                ScheduledTick<T> tick = list.get(i);
                ticker.accept(tick.pos(), tick.type());
            }
        } catch (Throwable thrown) {
            failures[index] = thrown;
        } finally {
            OwnerRandomContext.exit();
            if (wt != null) {
                wt.chunkDemandActive = priorChunkDemand;
                wt.clearChunkCache();
            }
            OwnerBodyMarker.exit();
            OwnerUnitPermit.exit();
            unbind(priorScope);
        }
    }

    /** Opens a random-tick collection batch for ServerChunkCache.tickChunks when parallel is enabled. */
    public static boolean beginRandomTickBatch(ServerLevel level) {
        if (!KernelSettings.entityParallel() || level == null || active()
            || ACTIVE_RANDOM_BATCH.get() != null) {
            return false;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() <= 1) {
            return false;
        }
        ACTIVE_RANDOM_BATCH.set(new RandomTickBatch(level));
        return true;
    }

    /** Enqueues a chunk into the active random-tick batch instead of running tickChunk serially. */
    public static boolean enqueueRandomTickChunk(ServerLevel level, LevelChunk chunk, int randomTickSpeed) {
        RandomTickBatch batch = ACTIVE_RANDOM_BATCH.get();
        if (batch == null || batch.level != level) {
            return false;
        }
        batch.add(chunk, randomTickSpeed);
        return true;
    }

    /** Flushes the active random-tick batch via two-stage parallel sampling + 16-color disjoint waves. */
    public static void finishRandomTickBatch(ServerLevel level) {
        RandomTickBatch batch = ACTIVE_RANDOM_BATCH.get();
        if (batch == null || batch.level != level) {
            return;
        }
        ACTIVE_RANDOM_BATCH.remove();
        List<LevelChunk> chunks = batch.chunks;
        int count = chunks.size();
        int speed = batch.randomTickSpeed;
        if (count == 0) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (count < MIN_PARALLEL_RANDOM_CHUNKS || speed <= 0 || pool == null
            || !pool.accepting() || pool.count() <= 1) {
            for (int i = 0; i < count; i++) {
                level.tickChunk(chunks.get(i), speed);
            }
            return;
        }

        chunks.sort(Comparator.comparingLong(c -> c.getPos().toLong()));
        String worldId = level.dimension().location().toString();
        long seed = level.getSeed();
        ConcurrentHashMap<Long, SharedStream> worldStreams =
            RANDOM_STREAMS.computeIfAbsent(worldId, ignored -> new ConcurrentHashMap<>());
        boolean raining = level.isRaining();
        boolean thundering = raining && level.isThundering();
        int thunderChance = thunderChanceOf(level);

        ChunkSample[] samples = new ChunkSample[count];
        for (int i = 0; i < count; i++) {
            samples[i] = new ChunkSample(chunks.get(i));
        }

        pool.parallelFor(count, 8, (from, to) -> {
            for (int i = from; i < to; i++) {
                sampleChunk(samples[i], worldStreams, seed, worldId, speed, raining, thundering,
                    thunderChance);
            }
        });

        @SuppressWarnings("unchecked")
        List<ChunkSample>[] colorBuckets = new List[RANDOM_TICK_COLORS];
        List<ChunkSample> mainThreadSamples = null;

        for (int i = 0; i < count; i++) {
            ChunkSample s = samples[i];
            if (s.thunderHit && level instanceof TickLevelBridge bridge) {
                bridge.prts$tickThunder(s.chunk);
            }
            if (s.precipHits != null) {
                for (int p = 0, pn = s.precipHits.size(); p < pn; p++) {
                    level.tickPrecipitation(s.precipHits.get(p));
                }
            }
            if (s.parallelHits != null && !s.parallelHits.isEmpty()) {
                ChunkPos cp = s.chunk.getPos();
                int color = ((cp.x & 3) << 2) | (cp.z & 3);
                if (colorBuckets[color] == null) {
                    colorBuckets[color] = new ArrayList<>(16);
                }
                colorBuckets[color].add(s);
            }
            if (s.mainThreadHits != null && !s.mainThreadHits.isEmpty()) {
                if (mainThreadSamples == null) {
                    mainThreadSamples = new ArrayList<>(16);
                }
                mainThreadSamples.add(s);
            }
        }

        long parallelHitsTotal = 0L;
        for (int color = 0; color < RANDOM_TICK_COLORS; color++) {
            List<ChunkSample> bucket = colorBuckets[color];
            if (bucket == null || bucket.isEmpty()) {
                continue;
            }
            int bSize = bucket.size();
            if (bSize < MIN_COLOR_PARALLEL_CHUNKS) {
                for (int i = 0; i < bSize; i++) {
                    executeSampleOnServerThread(level, bucket.get(i), true);
                }
                continue;
            }
            Scope[] scopes = new Scope[bSize];
            Throwable[] failures = new Throwable[bSize];
            for (int i = 0; i < bSize; i++) {
                ChunkPos cp = bucket.get(i).chunk.getPos();
                LongOpenHashSet owned = new LongOpenHashSet(16);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        owned.add(ChunkPos.asLong(cp.x + dx, cp.z + dz));
                    }
                }
                scopes[i] = new Scope(level, SharedBlockMutex.Owner.RANDOM_TICK, owned, null, null);
                parallelHitsTotal += bucket.get(i).parallelHits.size();
            }

            AtomicInteger cursor = new AtomicInteger(0);
            int workers = Math.min(pool.count(), bSize);
            List<CompletableFuture<Void>> futures = new ArrayList<>(workers);
            for (int w = 0; w < workers; w++) {
                WorkerPool.GenericHandle h = pool.submitGeneric(ignored -> {
                    int idx;
                    while ((idx = cursor.getAndAdd(1)) < bSize) {
                        runRandomChunkOnWorker(level, worldId, bucket.get(idx), scopes[idx],
                            failures, idx);
                    }
                }, NO_CANCEL);
                if (h != null) {
                    futures.add(h.future());
                }
            }
            if (futures.isEmpty()) {
                for (int i = 0; i < bSize; i++) {
                    executeSampleOnServerThread(level, bucket.get(i), true);
                }
                continue;
            }
            pumpHostUntilDone(futures);
            for (int i = 0; i < bSize; i++) {
                scopes[i].flushOnServerThread();
            }
            for (int i = 0; i < bSize; i++) {
                if (failures[i] != null) {
                    rethrow(failures[i]);
                }
            }
        }

        if (mainThreadSamples != null) {
            for (int i = 0, n = mainThreadSamples.size(); i < n; i++) {
                executeSampleOnServerThread(level, mainThreadSamples.get(i), false);
            }
        }

        RANDOM_BATCHES_PARALLEL.incrementAndGet();
        RANDOM_HITS_PARALLEL.addAndGet(parallelHitsTotal);
    }

    private static void sampleChunk(ChunkSample sample, ConcurrentHashMap<Long, SharedStream> streams,
                                    long seed, String worldId, int speed, boolean raining,
                                    boolean thundering, int thunderChance) {
        LevelChunk chunk = sample.chunk;
        ChunkPos cp = chunk.getPos();
        long chunkKey = cp.toLong();
        SharedStream rng = streams.computeIfAbsent(chunkKey,
            k -> new SharedStream(StreamKey.of(seed, worldId, worldId, "random_tick", k)));
        int minX = cp.getMinBlockX();
        int minZ = cp.getMinBlockZ();

        if (thundering && thunderChance > 0 && rng.nextInt(thunderChance) == 0) {
            sample.thunderHit = true;
        }
        if (raining) {
            for (int i = 0; i < speed; i++) {
                if (rng.nextInt(48) == 0) {
                    int packed = rng.nextInt();
                    int rx = minX + (packed & 15);
                    int rz = minZ + ((packed >> 8) & 15);
                    if (sample.precipHits == null) {
                        sample.precipHits = new ArrayList<>(2);
                    }
                    sample.precipHits.add(new BlockPos(rx, 0, rz));
                }
            }
        }

        LevelChunkSection[] sections = chunk.getSections();
        for (int secIdx = 0; secIdx < sections.length; secIdx++) {
            LevelChunkSection section = sections[secIdx];
            if (section == null || !section.isRandomlyTicking()) {
                continue;
            }
            int minY = chunk.getSectionYFromSectionIndex(secIdx) << 4;
            for (int i = 0; i < speed; i++) {
                int packed = rng.nextInt();
                int lx = packed & 15;
                int lz = (packed >> 8) & 15;
                int ly = (packed >> 16) & 15;
                BlockState state = section.getBlockState(lx, ly, lz);
                boolean blockRand = state.isRandomlyTicking();
                FluidState fluidState = state.getFluidState();
                boolean fluidRand = fluidState.isRandomlyTicking();
                if (!blockRand && !fluidRand) {
                    continue;
                }
                boolean mainOnly = isMainThreadRandomBlock(state);
                RandomHit hit = new RandomHit(minX + lx, minY + ly, minZ + lz, blockRand, fluidRand,
                    mainOnly);
                if (mainOnly) {
                    if (sample.mainThreadHits == null) {
                        sample.mainThreadHits = new ArrayList<>(2);
                    }
                    sample.mainThreadHits.add(hit);
                } else {
                    if (sample.parallelHits == null) {
                        sample.parallelHits = new ArrayList<>(4);
                    }
                    sample.parallelHits.add(hit);
                }
            }
        }
    }

    private static boolean isMainThreadRandomBlock(BlockState state) {
        if (state.hasBlockEntity()) {
            return true;
        }
        Block b = state.getBlock();
        return b instanceof SaplingBlock || b instanceof MushroomBlock
            || b instanceof FungusBlock || b instanceof BambooStalkBlock;
    }

    private static void runRandomChunkOnWorker(ServerLevel level, String worldId, ChunkSample sample,
                                               Scope scope, Throwable[] failures, int index) {
        WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        Scope priorScope = bind(scope);
        boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease("random-chunk:" + sample.chunk.getPos().toLong());
        OwnerBodyMarker.enter();
        if (wt != null) {
            wt.chunkDemandActive = true;
        }
        OwnerRandomContext.enter(level, "random_tick", sample.chunk.getPos().toLong());
        try {
            executeHits(level, sample.parallelHits);
        } catch (Throwable thrown) {
            failures[index] = thrown;
        } finally {
            OwnerRandomContext.exit();
            if (wt != null) {
                wt.chunkDemandActive = priorChunkDemand;
                wt.clearChunkCache();
            }
            OwnerBodyMarker.exit();
            OwnerUnitPermit.exit();
            unbind(priorScope);
        }
    }

    private static void executeSampleOnServerThread(ServerLevel level, ChunkSample sample,
                                                    boolean parallelList) {
        List<RandomHit> hits = parallelList ? sample.parallelHits : sample.mainThreadHits;
        if (hits != null) {
            executeHits(level, hits);
        }
    }

    private static void executeHits(ServerLevel level, List<RandomHit> hits) {
        for (int i = 0, n = hits.size(); i < n; i++) {
            RandomHit hit = hits.get(i);
            BlockPos pos = new BlockPos(hit.x(), hit.y(), hit.z());
            BlockState state = level.getBlockState(pos);
            if (hit.blockTick() && state.isRandomlyTicking()) {
                ArclightCaptures.captureTickingBlock(level, pos);
                try {
                    state.randomTick(level, pos, level.random);
                } finally {
                    ArclightCaptures.resetTickingBlock();
                }
            }
            if (hit.fluidTick()) {
                FluidState fluid = state.getFluidState();
                if (fluid.isRandomlyTicking()) {
                    fluid.randomTick(level, pos, level.random);
                }
            }
        }
    }

    private static int thunderChanceOf(ServerLevel level) {
        try {
            if (level instanceof WorldBridge wb && wb.bridge$spigotConfig() != null) {
                return wb.bridge$spigotConfig().thunderChance;
            }
        } catch (Throwable ignored) {
        }
        return 100000;
    }

    private static void pumpHostUntilDone(List<CompletableFuture<Void>> futures) {
        int n = futures.size();
        for (int i = 0; i < n; i++) {
            CompletableFuture<Void> f = futures.get(i);
            while (!f.isDone()) {
                OwnerReadDemand.service();
                OwnerHostEventDispatch.service();
                if (!f.isDone()) {
                    Thread.onSpinWait();
                }
            }
            f.join();
        }
        OwnerReadDemand.service();
        OwnerHostEventDispatch.service();
    }

    private static Scope bind(Scope scope) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            Scope prior = (Scope) wt.tickParallelScope;
            wt.tickParallelScope = scope;
            return prior;
        }
        Scope prior = FALLBACK_SCOPE.get();
        if (prior == null) {
            NON_WORKER_SCOPES.incrementAndGet();
        }
        FALLBACK_SCOPE.set(scope);
        return prior;
    }

    private static void unbind(Scope prior) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            wt.tickParallelScope = prior;
            return;
        }
        if (prior == null) {
            Scope old = FALLBACK_SCOPE.get();
            FALLBACK_SCOPE.remove();
            if (old != null) {
                NON_WORKER_SCOPES.decrementAndGet();
            }
        } else {
            FALLBACK_SCOPE.set(prior);
        }
    }

    private static void rethrow(Throwable t) {
        if (t instanceof RuntimeException re) {
            throw re;
        }
        if (t instanceof Error err) {
            throw err;
        }
        throw new IllegalStateException("parallel tick execution failed", t);
    }

    public static long scheduledWavesParallel() {
        return SCHEDULED_WAVES_PARALLEL.get();
    }

    public static long scheduledIslandsExecuted() {
        return SCHEDULED_ISLANDS_EXECUTED.get();
    }

    public static long scheduledTicksExecuted() {
        return SCHEDULED_TICKS_EXECUTED.get();
    }

    public static long randomBatchesParallel() {
        return RANDOM_BATCHES_PARALLEL.get();
    }

    public static long randomHitsParallel() {
        return RANDOM_HITS_PARALLEL.get();
    }

    public static long hostBoundaryEscalations() {
        return HOST_BOUNDARY_ESCALATIONS.get();
    }

    /** Clears per-world stream/mutex caches on world unload or test reset. */
    public static void clearWorld(String worldId) {
        if (worldId != null) {
            WORLD_MUTEXES.remove(worldId);
            RANDOM_STREAMS.remove(worldId);
            WAVEFRONTS.remove(worldId);
        }
    }
}
