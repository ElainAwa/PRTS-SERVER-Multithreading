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
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyRuleRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime;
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

    /** Bridge on ChunkHolder exposing dirty-broadcast state, enqueue latch, and live broadcast chunk. */
    public interface DirtyBroadcastBridge {
        boolean prts$isDirtyBroadcast();

        LevelChunk prts$peekTickingChunk();

        void prts$clearBroadcastEnqueue();

        boolean prts$tryRequeueDirtyBroadcast();

        LevelChunk prts$resolveBroadcastChunk();
    }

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
        final boolean boxOwned;
        final int boxCenterX;
        final int boxCenterZ;
        final int boxRadius;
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
            this.boxOwned = false;
            this.boxCenterX = 0;
            this.boxCenterZ = 0;
            this.boxRadius = 0;
            this.activeTicksQueue = activeTicksQueue;
            this.islandTicks = islandTicks;
        }

        Scope(ServerLevel level, SharedBlockMutex.Owner owner, int centerX, int centerZ, int radius,
              LevelTicks<?> activeTicksQueue, List<ScheduledTick<?>> islandTicks) {
            this.level = level;
            this.owner = owner;
            this.ownedChunks = null;
            this.boxOwned = true;
            this.boxCenterX = centerX;
            this.boxCenterZ = centerZ;
            this.boxRadius = radius;
            this.activeTicksQueue = activeTicksQueue;
            this.islandTicks = islandTicks;
        }

        public boolean ownsChunk(Level target, BlockPos pos) {
            if (target != this.level || pos == null) {
                return false;
            }
            int cx = pos.getX() >> 4;
            int cz = pos.getZ() >> 4;
            if (this.boxOwned) {
                return Math.abs(cx - this.boxCenterX) <= this.boxRadius
                    && Math.abs(cz - this.boxCenterZ) <= this.boxRadius;
            }
            return this.ownedChunks != null && this.ownedChunks.contains(ChunkPos.asLong(cx, cz));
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

        boolean hasDeferred() {
            return (this.deferredSchedules != null && !this.deferredSchedules.isEmpty())
                || (this.deferredPostActions != null && !this.deferredPostActions.isEmpty())
                || (this.deferredNavInvalidations != null && !this.deferredNavInvalidations.isEmpty());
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

    private static final int MIN_PARALLEL_TICKS = 8;
    private static final int MIN_PARALLEL_RANDOM_CHUNKS = 32;
    private static final int FLUID_ISLAND_MERGE_RADIUS = 2;
    private static final int BLOCK_ISLAND_MERGE_RADIUS = 3;
    private static final int RANDOM_TICK_COLORS = 9;
    private static final int MIN_COLOR_PARALLEL_CHUNKS = 12;

    private static final ClassValue<Boolean> VANILLA_TYPE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return type.getName().startsWith("net.minecraft.");
        }
    };

    private static boolean isVanillaTickType(Object type) {
        return type != null && VANILLA_TYPE.get(type.getClass());
    }

    private static <T> void runModTicksOnHost(ServerLevel level, boolean fluid,
                                              List<ScheduledTick<T>> modTicks,
                                              BiConsumer<BlockPos, T> ticker) {
        if (modTicks == null || modTicks.isEmpty()) {
            return;
        }
        if (KernelSettings.modParallel() && !fluid && modTicks.size() >= 2) {
            String worldId = level.dimension().location().toString();
            List<ModTopologyWaveRuntime.WorkUnit> modUnits = new ArrayList<>(modTicks.size());
            List<ScheduledTick<T>> l0Ticks = null;
            for (int i = 0, n = modTicks.size(); i < n; i++) {
                ScheduledTick<T> t = modTicks.get(i);
                ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
                    t.type(), worldId, t.pos(), Long.MIN_VALUE, ModDomain.Kind.SCHEDULED_TICK);
                if (!res.tier().allowsParallelWave()) {
                    if (l0Ticks == null) {
                        l0Ticks = new ArrayList<>(4);
                    }
                    l0Ticks.add(t);
                    continue;
                }
                long[] seed = new long[]{ChunkPos.asLong(t.pos().getX() >> 4, t.pos().getZ() >> 4)};
                modUnits.add(new ModTopologyWaveRuntime.WorkUnit(
                    worldId, res.laneGroupId(), ModDomain.Kind.SCHEDULED_TICK, res.tier(),
                    res.topologyKey(), res.processMutexKey(), seed, res.footprintRadius(),
                    () -> ticker.accept(t.pos(), t.type())));
            }
            if (!modUnits.isEmpty()) {
                ModTopologyWaveRuntime.runWave(level, ModDomain.Kind.SCHEDULED_TICK, modUnits);
            }
            if (l0Ticks == null || l0Ticks.isEmpty()) {
                return;
            }
            final List<ScheduledTick<T>> remainingHost = l0Ticks;
            MultiWorldTickRuntime.runOnHostWithLevel(level, () -> {
                for (int i = 0, n = remainingHost.size(); i < n; i++) {
                    ScheduledTick<T> t = remainingHost.get(i);
                    ticker.accept(t.pos(), t.type());
                }
                return null;
            });
            return;
        }
        Runnable body = () -> {
            for (int i = 0, n = modTicks.size(); i < n; i++) {
                ScheduledTick<T> t = modTicks.get(i);
                ticker.accept(t.pos(), t.type());
            }
        };
        MultiWorldTickRuntime.runOnHostWithLevel(level, () -> {
            body.run();
            return null;
        });
    }

    private static volatile java.util.function.BooleanSupplier CREATE_FLUID_SOURCE_PROBE = () -> true;

    /** Installs a live NeoForge CreateFluidSourceEvent listener probe (fail-closed default true). */
    public static void installCreateFluidSourceProbe(java.util.function.BooleanSupplier probe) {
        CREATE_FLUID_SOURCE_PROBE = probe == null ? () -> true : probe;
    }

    /** Returns true when any NeoForge mod listens to CreateFluidSourceEvent. */
    public static boolean hasCreateFluidSourceListeners() {
        return CREATE_FLUID_SOURCE_PROBE.getAsBoolean();
    }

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
    private static final ConcurrentHashMap<String, io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream>> RANDOM_STREAMS =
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
        if (total == 0) {
            return false;
        }
        boolean primary = io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
        if (total < MIN_PARALLEL_TICKS) {
            if (primary) {
                return false;
            }
            boolean hasModTick = false;
            for (ScheduledTick<T> t : toRunThisTick) {
                if (!isVanillaTickType(t.type())) {
                    hasModTick = true;
                    break;
                }
            }
            if (!hasModTick) {
                return false;
            }
            List<ScheduledTick<T>> vanillaSmall = new ArrayList<>(total);
            List<ScheduledTick<T>> modSmall = new ArrayList<>(total);
            ScheduledTick<T> polledSmall;
            while ((polledSmall = toRunThisTick.poll()) != null) {
                alreadyRunThisTick.add(polledSmall);
                if (isVanillaTickType(polledSmall.type())) {
                    vanillaSmall.add(polledSmall);
                } else {
                    modSmall.add(polledSmall);
                }
            }
            if (!toRunThisTickSet.isEmpty()) {
                toRunThisTickSet.clear();
            }
            for (int i = 0, n = vanillaSmall.size(); i < n; i++) {
                ScheduledTick<T> t = vanillaSmall.get(i);
                ticker.accept(t.pos(), t.type());
            }
            runModTicksOnHost(level, fluid, modSmall, ticker);
            return true;
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (pool == null || !pool.accepting() || pool.count() <= 1) {
            return false;
        }

        List<ScheduledTick<T>> drained = new ArrayList<>(total);
        List<ScheduledTick<T>> modTicks = null;
        ScheduledTick<T> polled;
        while ((polled = toRunThisTick.poll()) != null) {
            alreadyRunThisTick.add(polled);
            if (isVanillaTickType(polled.type())) {
                drained.add(polled);
            } else {
                if (modTicks == null) {
                    modTicks = new ArrayList<>(4);
                }
                modTicks.add(polled);
            }
        }
        if (!toRunThisTickSet.isEmpty()) {
            toRunThisTickSet.clear();
        }
        int vanillaTotal = drained.size();
        if (vanillaTotal < MIN_PARALLEL_TICKS) {
            for (int i = 0; i < vanillaTotal; i++) {
                ScheduledTick<T> t = drained.get(i);
                ticker.accept(t.pos(), t.type());
            }
            runModTicksOnHost(level, fluid, modTicks, ticker);
            return true;
        }

        int mergeRadius = fluid ? FLUID_ISLAND_MERGE_RADIUS : BLOCK_ISLAND_MERGE_RADIUS;
        List<Island<T>> islands = partitionIslands(drained, mergeRadius);
        List<ScheduledTick<T>> megaFluidTicks = null;
        if (fluid && vanillaTotal >= 64) {
            List<Island<T>> normal = null;
            for (int i = 0, n = islands.size(); i < n; i++) {
                Island<T> isl = islands.get(i);
                if (isl.ticks.size() >= 64 && isl.ownedChunks.size() >= 4) {
                    if (megaFluidTicks == null) {
                        megaFluidTicks = new ArrayList<>(isl.ticks.size());
                    }
                    megaFluidTicks.addAll(isl.ticks);
                    if (normal == null) {
                        normal = new ArrayList<>(n);
                        for (int k = 0; k < i; k++) {
                            normal.add(islands.get(k));
                        }
                    }
                } else if (normal != null) {
                    normal.add(isl);
                }
            }
            if (normal != null) {
                islands = normal;
            }
        }
        if (islands.isEmpty()) {
            if (megaFluidTicks != null) {
                runColoredFluidTickWave(level, ownerTicks, megaFluidTicks, ticker, pool);
            }
            runModTicksOnHost(level, fluid, modTicks, ticker);
            return true;
        }
        if (islands.size() == 1 && megaFluidTicks == null) {
            for (int i = 0; i < vanillaTotal; i++) {
                ScheduledTick<T> t = drained.get(i);
                ticker.accept(t.pos(), t.type());
            }
            runModTicksOnHost(level, fluid, modTicks, ticker);
            return true;
        }

        final List<Island<T>> finalIslands = islands;
        int islandCount = finalIslands.size();
        // LPT ordering: run largest islands first so heavy lava/water falls do not create a tail.
        if (islandCount > 2) {
            finalIslands.sort((a, b) -> Integer.compare(b.ticks.size(), a.ticks.size()));
        }
        Scope[] scopes = new Scope[islandCount];
        Throwable[] failures = new Throwable[islandCount];
        for (int i = 0; i < islandCount; i++) {
            Island<T> island = finalIslands.get(i);
            scopes[i] = new Scope(level, SharedBlockMutex.Owner.REDSTONE, island.ownedChunks,
                ownerTicks, (List<ScheduledTick<?>>) (List<?>) island.ticks);
        }

        String worldId = level.dimension().location().toString();
        String business = fluid ? "fluid_tick" : "block_tick";
        AtomicInteger cursor = new AtomicInteger(0);
        AtomicInteger remaining = new AtomicInteger(islandCount);
        CompletableFuture<Void> waveDone = new CompletableFuture<>();
        int workers = primary ? Math.min(pool.count(), islandCount)
            : Math.min(Math.max(12, pool.count() - 3), islandCount - 1);
        int submitted = 0;
        for (int w = 0; w < workers; w++) {
            WorkerPool.GenericHandle h = pool.submitGeneric(ignored -> {
                WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
                boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
                boolean enteredPermit = !OwnerUnitPermit.authorized();
                boolean enteredBody = !OwnerBodyMarker.active();
                if (enteredPermit) {
                    OwnerUnitPermit.enter(worldId);
                    OwnerUnitPermit.bindLease("tick-wave:" + worldId);
                }
                if (enteredBody) {
                    OwnerBodyMarker.enter();
                }
                if (wt != null) {
                    wt.chunkDemandActive = true;
                }
                int doneLocal = 0;
                try {
                    int idx;
                    while ((idx = cursor.getAndIncrement()) < islandCount) {
                        try {
                            runIslandBody(level, business, finalIslands.get(idx), scopes[idx],
                                ticker, failures, idx);
                        } finally {
                            doneLocal++;
                        }
                    }
                } finally {
                    if (wt != null) {
                        wt.chunkDemandActive = priorChunkDemand;
                        wt.clearChunkCache();
                    }
                    if (enteredBody) {
                        OwnerBodyMarker.exit();
                    }
                    if (enteredPermit) {
                        OwnerUnitPermit.exit();
                    }
                    if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                        waveDone.complete(null);
                    }
                }
            }, NO_CANCEL);
            if (h != null) {
                submitted++;
            }
        }
        if (!primary) {
            WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
            boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
            boolean enteredPermit = !OwnerUnitPermit.authorized();
            boolean enteredBody = !OwnerBodyMarker.active();
            if (enteredPermit) {
                OwnerUnitPermit.enter(worldId);
                OwnerUnitPermit.bindLease("tick-wave:" + worldId);
            }
            if (enteredBody) {
                OwnerBodyMarker.enter();
            }
            if (wt != null) {
                wt.chunkDemandActive = true;
            }
            int doneLocal = 0;
            try {
                int idx;
                while ((idx = cursor.getAndIncrement()) < islandCount) {
                    try {
                        runIslandBody(level, business, finalIslands.get(idx), scopes[idx],
                            ticker, failures, idx);
                    } finally {
                        doneLocal++;
                    }
                }
            } finally {
                if (wt != null) {
                    wt.chunkDemandActive = priorChunkDemand;
                    wt.clearChunkCache();
                }
                if (enteredBody) {
                    OwnerBodyMarker.exit();
                }
                if (enteredPermit) {
                    OwnerUnitPermit.exit();
                }
                if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                    waveDone.complete(null);
                }
            }
        }
        if (submitted == 0 && primary) {
            for (int i = 0; i < vanillaTotal; i++) {
                ScheduledTick<T> t = drained.get(i);
                ticker.accept(t.pos(), t.type());
            }
            runModTicksOnHost(level, fluid, modTicks, ticker);
            return true;
        }

        if (!waveDone.isDone()) {
            pumpHostUntilDone(waveDone);
        }

        for (int i = 0; i < islandCount; i++) {
            if (scopes[i].hasDeferred()) {
                scopes[i].flushOnServerThread();
            }
        }
        SCHEDULED_WAVES_PARALLEL.incrementAndGet();
        SCHEDULED_ISLANDS_EXECUTED.addAndGet(islandCount);
        SCHEDULED_TICKS_EXECUTED.addAndGet(vanillaTotal);

        for (int i = 0; i < islandCount; i++) {
            if (failures[i] != null) {
                rethrow(failures[i]);
            }
        }
        if (megaFluidTicks != null) {
            runColoredFluidTickWave(level, ownerTicks, megaFluidTicks, ticker, pool);
        }
        runModTicksOnHost(level, fluid, modTicks, ticker);
        return true;
    }

    /** Breaks giant fluid mega-islands into greedy conflict-free spatial waves: radius-1 waves for
     * chunk-interior ticks (local x/z in [1,14], writes stay in own chunk and reads span <=5 blocks)
     * plus radius-2 waves for chunk-border ticks. Greedy coloring packs the heaviest chunks first to
     * minimize sequential tick barriers and thread wakeups while preserving strict disjointness. */
    @SuppressWarnings("unchecked")
    private static <T> void runColoredFluidTickWave(ServerLevel level, LevelTicks<T> ownerTicks,
                                                    List<ScheduledTick<T>> drained,
                                                    BiConsumer<BlockPos, T> ticker,
                                                    WorkerPool pool) {
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>> interiorByChunk = null;
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>> borderByChunk = null;
        int borderTickCount = 0;
        for (int i = 0, n = drained.size(); i < n; i++) {
            ScheduledTick<T> t = drained.get(i);
            int x = t.pos().getX();
            int z = t.pos().getZ();
            int lx = x & 15;
            int lz = z & 15;
            long key = ChunkPos.asLong(x >> 4, z >> 4);
            if (lx >= 1 && lx <= 14 && lz >= 1 && lz <= 14) {
                if (interiorByChunk == null) {
                    interiorByChunk = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(64);
                }
                List<ScheduledTick<T>> list = interiorByChunk.get(key);
                if (list == null) {
                    list = new ArrayList<>(8);
                    interiorByChunk.put(key, list);
                }
                list.add(t);
            } else {
                if (borderByChunk == null) {
                    borderByChunk = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(32);
                }
                List<ScheduledTick<T>> list = borderByChunk.get(key);
                if (list == null) {
                    list = new ArrayList<>(4);
                    borderByChunk.put(key, list);
                }
                list.add(t);
                borderTickCount++;
            }
        }
        int totalIslands = 0;
        if (interiorByChunk != null && !interiorByChunk.isEmpty()) {
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>>[] interiorWaves =
                packGreedySpatialWaves(interiorByChunk, 2);
            totalIslands += runColorBucketGroup(level, ownerTicks, interiorWaves, ticker, pool);
        }
        if (borderByChunk != null && !borderByChunk.isEmpty()) {
            if (borderTickCount >= 16 && borderByChunk.size() >= 2) {
                it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>>[] borderWaves =
                    packGreedySpatialWaves(borderByChunk, 2);
                totalIslands += runColorBucketGroup(level, ownerTicks, borderWaves, ticker, pool);
            } else {
                var bit = it.unimi.dsi.fastutil.longs.Long2ObjectMaps.fastIterator(borderByChunk);
                while (bit.hasNext()) {
                    List<ScheduledTick<T>> list = bit.next().getValue();
                    for (int i = 0, bn = list.size(); i < bn; i++) {
                        ScheduledTick<T> t = list.get(i);
                        ticker.accept(t.pos(), t.type());
                    }
                    totalIslands++;
                }
            }
        }
        SCHEDULED_WAVES_PARALLEL.incrementAndGet();
        SCHEDULED_ISLANDS_EXECUTED.addAndGet(totalIslands);
        SCHEDULED_TICKS_EXECUTED.addAndGet(drained.size());
    }

    /** Packs chunks into the minimum number of pairwise conflict-free waves where no two chunks in
     * the same wave are within Chebyshev distance {@code conflictRadius}, ordering heaviest chunks
     * first so stragglers run concurrently in wave 0. */
    @SuppressWarnings("unchecked")
    static <T> it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>>[] packGreedySpatialWaves(
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>> byChunk,
            int conflictRadius) {
        int count = byChunk.size();
        if (count <= 1) {
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>>[] single =
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap[1];
            single[0] = byChunk;
            return single;
        }
        long[] keys = new long[count];
        List<ScheduledTick<T>>[] lists = new List[count];
        Integer[] order = new Integer[count];
        int idx = 0;
        var chunkIt = it.unimi.dsi.fastutil.longs.Long2ObjectMaps.fastIterator(byChunk);
        while (chunkIt.hasNext()) {
            var e = chunkIt.next();
            keys[idx] = e.getLongKey();
            lists[idx] = e.getValue();
            order[idx] = idx;
            idx++;
        }
        java.util.Arrays.sort(order, (a, b) -> {
            int cmp = Integer.compare(lists[b].size(), lists[a].size());
            return cmp != 0 ? cmp : Long.compare(keys[a], keys[b]);
        });
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap assigned =
            new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(count * 2);
        assigned.defaultReturnValue(-1);
        int[] waveOf = new int[count];
        int maxWave = 0;
        for (int oi = 0; oi < count; oi++) {
            int slot = order[oi];
            long ck = keys[slot];
            int cx = ChunkPos.getX(ck);
            int cz = ChunkPos.getZ(ck);
            long usedMask = 0L;
            for (int dx = -conflictRadius; dx <= conflictRadius; dx++) {
                for (int dz = -conflictRadius; dz <= conflictRadius; dz++) {
                    if (dx == 0 && dz == 0) {
                        continue;
                    }
                    int neighborWave = assigned.get(ChunkPos.asLong(cx + dx, cz + dz));
                    if (neighborWave >= 0 && neighborWave < 64) {
                        usedMask |= (1L << neighborWave);
                    }
                }
            }
            int wave = Long.numberOfTrailingZeros(~usedMask);
            if (wave >= 64) {
                wave = maxWave;
            }
            assigned.put(ck, wave);
            waveOf[slot] = wave;
            if (wave + 1 > maxWave) {
                maxWave = wave + 1;
            }
        }
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>>[] waves =
            new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap[maxWave];
        for (int i = 0; i < count; i++) {
            int w = waveOf[i];
            var map = waves[w];
            if (map == null) {
                map = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(Math.max(4, count / maxWave + 2));
                waves[w] = map;
            }
            map.put(keys[i], lists[i]);
        }
        return waves;
    }

    @SuppressWarnings("unchecked")
    private static <T> int runColorBucketGroup(
            ServerLevel level, LevelTicks<T> ownerTicks,
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>>[] colorMaps,
            BiConsumer<BlockPos, T> ticker, WorkerPool pool) {
        String worldId = level.dimension().location().toString();
        int totalIslands = 0;
        for (int color = 0; color < colorMaps.length; color++) {
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>> cmap = colorMaps[color];
            if (cmap == null || cmap.isEmpty()) {
                continue;
            }
            int chunkCount = cmap.size();
            if (chunkCount == 1) {
                List<ScheduledTick<T>> single = cmap.values().iterator().next();
                for (int i = 0, n = single.size(); i < n; i++) {
                    ScheduledTick<T> t = single.get(i);
                    ticker.accept(t.pos(), t.type());
                }
                totalIslands++;
                continue;
            }
            if (chunkCount == 2) {
                int tickSum = 0;
                for (List<ScheduledTick<T>> l : cmap.values()) {
                    tickSum += l.size();
                }
                if (tickSum <= 6) {
                    for (List<ScheduledTick<T>> l : cmap.values()) {
                        for (int i = 0, n = l.size(); i < n; i++) {
                            ScheduledTick<T> t = l.get(i);
                            ticker.accept(t.pos(), t.type());
                        }
                    }
                    totalIslands += chunkCount;
                    continue;
                }
            }
            Island<T>[] passIslands = new Island[chunkCount];
            Scope[] scopes = new Scope[chunkCount];
            Throwable[] failures = new Throwable[chunkCount];
            int idx = 0;
            var fit = it.unimi.dsi.fastutil.longs.Long2ObjectMaps.fastIterator(cmap);
            while (fit.hasNext()) {
                var entry = fit.next();
                long ck = entry.getLongKey();
                List<ScheduledTick<T>> ticks = entry.getValue();
                passIslands[idx] = new Island<>(idx, ticks, null, ck);
                idx++;
            }
            if (chunkCount > 4) {
                java.util.Arrays.sort(passIslands, (a, b) -> Integer.compare(b.ticks.size(), a.ticks.size()));
            }
            for (int i = 0; i < chunkCount; i++) {
                long ck = passIslands[i].seedKey;
                scopes[i] = new Scope(level, SharedBlockMutex.Owner.REDSTONE,
                    ChunkPos.getX(ck), ChunkPos.getZ(ck), 1,
                    ownerTicks, (List<ScheduledTick<?>>) (List<?>) passIslands[i].ticks);
            }
            AtomicInteger cursor = new AtomicInteger(0);
            AtomicInteger remaining = new AtomicInteger(chunkCount);
            CompletableFuture<Void> waveDone = new CompletableFuture<>();
            Thread hostThread = Thread.currentThread();
            boolean primary = io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
            int workers = primary ? Math.min(pool.count(), chunkCount)
                : Math.min(Math.max(12, pool.count() - 3), chunkCount - 1);
            int submitted = 0;
            for (int w = 0; w < workers; w++) {
                WorkerPool.GenericHandle h = pool.submitHighPriorityGeneric(ignored -> {
                    WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
                    boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
                    boolean enteredPermit = !OwnerUnitPermit.authorized();
                    boolean enteredBody = !OwnerBodyMarker.active();
                    if (enteredPermit) {
                        OwnerUnitPermit.enter(worldId);
                        OwnerUnitPermit.bindLease("fluid-color:" + worldId);
                    }
                    if (enteredBody) {
                        OwnerBodyMarker.enter();
                    }
                    if (wt != null) {
                        wt.chunkDemandActive = true;
                    }
                    int doneLocal = 0;
                    try {
                        int slot;
                        while ((slot = cursor.getAndIncrement()) < chunkCount) {
                            try {
                                runIslandBody(level, "fluid_tick", passIslands[slot],
                                    scopes[slot], ticker, failures, slot);
                            } finally {
                                doneLocal++;
                            }
                        }
                    } finally {
                        if (wt != null) {
                            wt.chunkDemandActive = priorChunkDemand;
                            wt.clearChunkCache();
                        }
                        if (enteredBody) {
                            OwnerBodyMarker.exit();
                        }
                        if (enteredPermit) {
                            OwnerUnitPermit.exit();
                        }
                        if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                            waveDone.complete(null);
                            java.util.concurrent.locks.LockSupport.unpark(hostThread);
                        }
                    }
                }, NO_CANCEL);
                if (h != null) {
                    submitted++;
                }
            }
            if (primary) {
                // Primary server thread must never bind a worker Scope while pumping host calls,
                // otherwise any escalated setBlock/destroyBlock/getBlockEntity runs inline and recurses.
                if (submitted == 0) {
                    for (int i = 0; i < chunkCount; i++) {
                        List<ScheduledTick<T>> list = passIslands[i].ticks;
                        for (int j = 0, n = list.size(); j < n; j++) {
                            ScheduledTick<T> t = list.get(j);
                            ticker.accept(t.pos(), t.type());
                        }
                    }
                    waveDone.complete(null);
                }
            } else {
                WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
                boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
                boolean enteredPermit = !OwnerUnitPermit.authorized();
                boolean enteredBody = !OwnerBodyMarker.active();
                if (enteredPermit) {
                    OwnerUnitPermit.enter(worldId);
                    OwnerUnitPermit.bindLease("fluid-color:" + worldId);
                }
                if (enteredBody) {
                    OwnerBodyMarker.enter();
                }
                if (wt != null) {
                    wt.chunkDemandActive = true;
                }
                int doneLocal = 0;
                try {
                    int slot;
                    while ((slot = cursor.getAndIncrement()) < chunkCount) {
                        try {
                            runIslandBody(level, "fluid_tick", passIslands[slot],
                                scopes[slot], ticker, failures, slot);
                        } finally {
                            doneLocal++;
                        }
                    }
                } finally {
                    if (wt != null) {
                        wt.chunkDemandActive = priorChunkDemand;
                        wt.clearChunkCache();
                    }
                    if (enteredBody) {
                        OwnerBodyMarker.exit();
                    }
                    if (enteredPermit) {
                        OwnerUnitPermit.exit();
                    }
                    if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                        waveDone.complete(null);
                    }
                }
            }
            if (!waveDone.isDone()) {
                pumpHostUntilDone(waveDone);
            }
            for (int i = 0; i < chunkCount; i++) {
                if (scopes[i].hasDeferred()) {
                    scopes[i].flushOnServerThread();
                }
            }
            for (int i = 0; i < chunkCount; i++) {
                if (failures[i] != null) {
                    rethrow(failures[i]);
                }
            }
            totalIslands += chunkCount;
        }
        return totalIslands;
    }

    private static <T> void runIslandBody(ServerLevel level, String business,
                                          Island<T> island, Scope scope,
                                          BiConsumer<BlockPos, T> ticker,
                                          Throwable[] failures, int index) {
        Scope priorScope = bind(scope);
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
            unbind(priorScope);
        }
    }

    /** Opens a random-tick collection batch for ServerChunkCache.tickChunks when parallel is enabled. */
    public static boolean beginRandomTickBatch(ServerLevel level) {
        if (!KernelSettings.entityParallel() || level == null || active()
            || ACTIVE_RANDOM_BATCH.get() != null) {
            return false;
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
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

    /** Handle for an asynchronously launched read-only random-tick sampling wave overlapped with NaturalSpawner. */
    public static final class PreparedRandomBatch {
        final ServerLevel level;
        final String worldId;
        final ChunkSample[] samples;
        final int count;
        final CompletableFuture<Void> samplingDone;

        PreparedRandomBatch(ServerLevel level, String worldId, ChunkSample[] samples, int count,
                            CompletableFuture<Void> samplingDone) {
            this.level = level;
            this.worldId = worldId;
            this.samples = samples;
            this.count = count;
            this.samplingDone = samplingDone;
        }
    }

    /** Launches the read-only random-tick sampling pass asynchronously so it overlaps with
     * NaturalSpawner.finishSpawnBatch before the 9-color mutation waves run. */
    public static PreparedRandomBatch startRandomTickSamplingAsync(ServerLevel level) {
        RandomTickBatch batch = ACTIVE_RANDOM_BATCH.get();
        if (batch == null || batch.level != level) {
            return null;
        }
        List<LevelChunk> chunks = batch.chunks;
        int count = chunks.size();
        int speed = batch.randomTickSpeed;
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (count < MIN_PARALLEL_RANDOM_CHUNKS || speed <= 0 || pool == null
            || !pool.accepting() || pool.count() < 3) {
            return null;
        }
        ACTIVE_RANDOM_BATCH.remove();
        LevelChunk[] chunkArr = chunks.toArray(new LevelChunk[count]);
        String worldId = level.dimension().location().toString();
        long seed = level.getSeed();
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream> worldStreams =
            RANDOM_STREAMS.computeIfAbsent(worldId,
                ignored -> new io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<>());
        boolean raining = level.isRaining();
        boolean thundering = raining && level.isThundering();
        int thunderChance = thunderChanceOf(level);
        ChunkSample[] samples = new ChunkSample[count];
        FluidState emptyFluid = net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState();

        int grain = 64;
        int totalSlices = (count + grain - 1) / grain;
        AtomicInteger cursor = new AtomicInteger(0);
        AtomicInteger remaining = new AtomicInteger(totalSlices);
        CompletableFuture<Void> samplingDone = new CompletableFuture<>();
        int workers = Math.min(Math.max(1, pool.count() / 2), totalSlices);
        int submitted = 0;
        for (int w = 0; w < workers; w++) {
            WorkerPool.GenericHandle h = pool.submitGeneric(ignored -> {
                int doneLocal = 0;
                int s;
                while ((s = cursor.getAndIncrement()) < totalSlices) {
                    int from = s * grain;
                    int to = Math.min(count, from + grain);
                    for (int i = from; i < to; i++) {
                        ChunkSample hit = sampleChunk(chunkArr[i], worldStreams, seed, worldId, speed,
                            raining, thundering, thunderChance, emptyFluid);
                        if (hit != null) {
                            samples[i] = hit;
                        }
                    }
                    doneLocal++;
                }
                if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                    samplingDone.complete(null);
                }
            }, NO_CANCEL);
            if (h != null) {
                submitted++;
            }
        }
        if (submitted == 0) {
            for (int i = 0; i < count; i++) {
                ChunkSample hit = sampleChunk(chunkArr[i], worldStreams, seed, worldId, speed,
                    raining, thundering, thunderChance, emptyFluid);
                if (hit != null) {
                    samples[i] = hit;
                }
            }
            samplingDone.complete(null);
        }
        return new PreparedRandomBatch(level, worldId, samples, count, samplingDone);
    }

    /** Joins an overlapping random-tick sampling wave and executes the 9-color disjoint mutation waves. */
    public static void finishPreparedRandomTickBatch(ServerLevel level, PreparedRandomBatch prepared) {
        if (prepared == null || prepared.level != level) {
            return;
        }
        if (!prepared.samplingDone.isDone()) {
            pumpHostUntilDone(prepared.samplingDone);
        } else {
            prepared.samplingDone.join();
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        executeSampledRandomBatch(level, prepared.worldId, prepared.samples, prepared.count, pool);
    }

    /** Flushes the active random-tick batch via two-stage parallel sampling + 9-color disjoint waves. */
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
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (count < MIN_PARALLEL_RANDOM_CHUNKS || speed <= 0 || pool == null
            || !pool.accepting() || pool.count() <= 1) {
            for (int i = 0; i < count; i++) {
                level.tickChunk(chunks.get(i), speed);
            }
            return;
        }

        String worldId = level.dimension().location().toString();
        long seed = level.getSeed();
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream> worldStreams =
            RANDOM_STREAMS.computeIfAbsent(worldId,
                ignored -> new io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<>());
        boolean raining = level.isRaining();
        boolean thundering = raining && level.isThundering();
        int thunderChance = thunderChanceOf(level);

        ChunkSample[] samples = new ChunkSample[count];
        FluidState emptyFluid = net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState();

        pool.parallelFor(count, 32, (from, to) -> {
            for (int i = from; i < to; i++) {
                ChunkSample hit = sampleChunk(chunks.get(i), worldStreams, seed, worldId, speed,
                    raining, thundering, thunderChance, emptyFluid);
                if (hit != null) {
                    samples[i] = hit;
                }
            }
        });
        executeSampledRandomBatch(level, worldId, samples, count, pool);
    }

    private static void executeSampledRandomBatch(ServerLevel level, String worldId,
                                                  ChunkSample[] samples, int count, WorkerPool pool) {

        @SuppressWarnings("unchecked")
        List<ChunkSample>[] colorBuckets = new List[RANDOM_TICK_COLORS];
        List<ChunkSample> mainThreadSamples = null;

        for (int i = 0; i < count; i++) {
            ChunkSample s = samples[i];
            if (s == null) {
                continue;
            }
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
                int color = Math.floorMod(cp.x, 3) * 3 + Math.floorMod(cp.z, 3);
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
                scopes[i] = new Scope(level, SharedBlockMutex.Owner.RANDOM_TICK, cp.x, cp.z, 1, null, null);
                parallelHitsTotal += bucket.get(i).parallelHits.size();
            }

            boolean onPrimary = io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
            if (!onPrimary) {
                pool.parallelFor(bSize, 8, (from, to) -> {
                    for (int idx = from; idx < to; idx++) {
                        runRandomChunkOnWorker(level, worldId, bucket.get(idx), scopes[idx],
                            failures, idx);
                    }
                });
            } else {
                AtomicInteger cursor = new AtomicInteger(0);
                AtomicInteger remaining = new AtomicInteger(bSize);
                CompletableFuture<Void> waveDone = new CompletableFuture<>();
                int workers = Math.min(pool.count(), bSize);
                int submitted = 0;
                for (int w = 0; w < workers; w++) {
                    WorkerPool.GenericHandle h = pool.submitGeneric(ignored -> {
                        int doneLocal = 0;
                        try {
                            int idx;
                            while ((idx = cursor.getAndAdd(1)) < bSize) {
                                try {
                                    runRandomChunkOnWorker(level, worldId, bucket.get(idx), scopes[idx],
                                        failures, idx);
                                } finally {
                                    doneLocal++;
                                }
                            }
                        } finally {
                            if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                                waveDone.complete(null);
                            }
                        }
                    }, NO_CANCEL);
                    if (h != null) {
                        submitted++;
                    }
                }
                if (submitted == 0) {
                    for (int i = 0; i < bSize; i++) {
                        executeSampleOnServerThread(level, bucket.get(i), true);
                    }
                    continue;
                }
                while (!waveDone.isDone()) {
                    OwnerReadDemand.service();
                    OwnerHostEventDispatch.service();
                    io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                        .drainWorkerSupportQueueIfHost();
                    int idx = cursor.getAndAdd(1);
                    if (idx >= bSize) {
                        break;
                    }
                    try {
                        runRandomChunkOnWorker(level, worldId, bucket.get(idx), scopes[idx],
                            failures, idx);
                    } finally {
                        if (remaining.decrementAndGet() == 0) {
                            waveDone.complete(null);
                        }
                    }
                }
                if (!waveDone.isDone()) {
                    pumpHostUntilDone(waveDone);
                }
            }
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
            final List<ChunkSample> hostSamples = mainThreadSamples;
            if (KernelSettings.modParallel()) {
                dispatchRandomMainOrModWave(level, hostSamples);
            } else {
                MultiWorldTickRuntime.runOnHostWithLevel(level, () -> {
                    for (int i = 0, n = hostSamples.size(); i < n; i++) {
                        executeSampleOnServerThread(level, hostSamples.get(i), false);
                    }
                    return null;
                });
            }
        }

        RANDOM_BATCHES_PARALLEL.incrementAndGet();
        RANDOM_HITS_PARALLEL.addAndGet(parallelHitsTotal);
    }

    private static ChunkSample sampleChunk(
            LevelChunk chunk,
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream> streams,
            long seed, String worldId, int speed, boolean raining,
            boolean thundering, int thunderChance, FluidState emptyFluid) {
        ChunkPos cp = chunk.getPos();
        long chunkKey = cp.toLong();
        SharedStream rng = streams.get(chunkKey);
        if (rng == null) {
            if (streams.size() > 32_768) {
                var fresh = new io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream>();
                RANDOM_STREAMS.replace(worldId, streams, fresh);
                streams = fresh;
            }
            rng = streams.computeIfAbsent(chunkKey,
                () -> new SharedStream(StreamKey.of(seed, worldId, worldId, "random_tick", chunkKey)));
        }
        int minX = cp.getMinBlockX();
        int minZ = cp.getMinBlockZ();
        ChunkSample sample = null;

        if (thundering && thunderChance > 0 && rng.nextInt(thunderChance) == 0) {
            sample = new ChunkSample(chunk);
            sample.thunderHit = true;
        }
        if (raining) {
            for (int i = 0; i < speed; i++) {
                if (rng.nextInt(48) == 0) {
                    int packed = rng.nextInt();
                    int rx = minX + (packed & 15);
                    int rz = minZ + ((packed >> 8) & 15);
                    if (sample == null) {
                        sample = new ChunkSample(chunk);
                    }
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
            boolean secBlocks = section.isRandomlyTickingBlocks();
            boolean secFluids = section.isRandomlyTickingFluids();
            if (!secBlocks && !secFluids) {
                continue;
            }
            int minY = chunk.getSectionYFromSectionIndex(secIdx) << 4;
            for (int i = 0; i < speed; i++) {
                int packed = rng.nextInt();
                int lx = packed & 15;
                int lz = (packed >> 8) & 15;
                int ly = (packed >> 16) & 15;
                BlockState state = section.getBlockState(lx, ly, lz);
                if (state.isAir()) {
                    continue;
                }
                boolean blockRand = secBlocks && state.isRandomlyTicking();
                boolean fluidRand = false;
                if (secFluids) {
                    FluidState fs = state.getFluidState();
                    fluidRand = fs != emptyFluid && fs.isRandomlyTicking();
                }
                if (!blockRand && !fluidRand) {
                    continue;
                }
                boolean mainOnly = isMainThreadRandomBlock(state);
                RandomHit hit = new RandomHit(minX + lx, minY + ly, minZ + lz, blockRand, fluidRand,
                    mainOnly);
                if (sample == null) {
                    sample = new ChunkSample(chunk);
                }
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
        return sample;
    }

    private static boolean isMainThreadRandomBlock(BlockState state) {
        if (state.hasBlockEntity()) {
            return true;
        }
        Block b = state.getBlock();
        if (!isVanillaTickType(b)) {
            return true;
        }
        return b instanceof SaplingBlock || b instanceof MushroomBlock
            || b instanceof FungusBlock || b instanceof BambooStalkBlock;
    }

    private static void runRandomChunkOnWorker(ServerLevel level, String worldId, ChunkSample sample,
                                               Scope scope, Throwable[] failures, int index) {
        WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        Scope priorScope = bind(scope);
        boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
        boolean enteredPermit = !OwnerUnitPermit.authorized();
        boolean enteredBody = !OwnerBodyMarker.active();
        if (enteredPermit) {
            OwnerUnitPermit.enter(worldId);
            OwnerUnitPermit.bindLease("random-chunk:" + sample.chunk.getPos().toLong());
        }
        if (enteredBody) {
            OwnerBodyMarker.enter();
        }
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
            if (enteredBody) {
                OwnerBodyMarker.exit();
            }
            if (enteredPermit) {
                OwnerUnitPermit.exit();
            }
            unbind(priorScope);
        }
    }

    private static void dispatchRandomMainOrModWave(ServerLevel level, List<ChunkSample> samples) {
        String worldId = level.dimension().location().toString();
        List<ModTopologyWaveRuntime.WorkUnit> modUnits = null;
        List<RandomHit> l0Hits = null;
        for (int i = 0, n = samples.size(); i < n; i++) {
            List<RandomHit> hits = samples.get(i).mainThreadHits;
            if (hits == null) {
                continue;
            }
            for (int j = 0, m = hits.size(); j < m; j++) {
                RandomHit hit = hits.get(j);
                BlockPos pos = new BlockPos(hit.x(), hit.y(), hit.z());
                BlockState state = level.getBlockState(pos);
                Block block = state.getBlock();
                if (!state.hasBlockEntity() && !isVanillaTickType(block) && hit.blockTick() && !hit.fluidTick()) {
                    ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
                        block, worldId, pos, Long.MIN_VALUE, ModDomain.Kind.RANDOM_TICK);
                    if (res.tier().allowsParallelWave()) {
                        if (modUnits == null) {
                            modUnits = new ArrayList<>(8);
                        }
                        long[] seed = new long[]{ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4)};
                        modUnits.add(new ModTopologyWaveRuntime.WorkUnit(
                            worldId, res.laneGroupId(), ModDomain.Kind.RANDOM_TICK, res.tier(),
                            res.topologyKey(), res.processMutexKey(), seed, res.footprintRadius(),
                            () -> executeSingleRandomHit(level, hit)));
                        continue;
                    }
                }
                if (l0Hits == null) {
                    l0Hits = new ArrayList<>(4);
                }
                l0Hits.add(hit);
            }
        }
        if (modUnits != null && !modUnits.isEmpty()) {
            ModTopologyWaveRuntime.runWave(level, ModDomain.Kind.RANDOM_TICK, modUnits);
        }
        if (l0Hits != null && !l0Hits.isEmpty()) {
            final List<RandomHit> hostHits = l0Hits;
            MultiWorldTickRuntime.runOnHostWithLevel(level, () -> {
                executeHits(level, hostHits);
                return null;
            });
        }
    }

    private static void executeSingleRandomHit(ServerLevel level, RandomHit hit) {
        BlockPos pos = new BlockPos(hit.x(), hit.y(), hit.z());
        BlockState state = level.getBlockState(pos);
        net.minecraft.util.RandomSource rand = level.getRandom();
        if (hit.blockTick() && state.isRandomlyTicking()) {
            ArclightCaptures.captureTickingBlock(level, pos);
            try {
                state.randomTick(level, pos, rand);
            } finally {
                ArclightCaptures.resetTickingBlock();
            }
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
        net.minecraft.util.RandomSource rand = level.getRandom();
        for (int i = 0, n = hits.size(); i < n; i++) {
            RandomHit hit = hits.get(i);
            BlockPos pos = new BlockPos(hit.x(), hit.y(), hit.z());
            BlockState state = level.getBlockState(pos);
            if (hit.blockTick() && state.isRandomlyTicking()) {
                ArclightCaptures.captureTickingBlock(level, pos);
                try {
                    state.randomTick(level, pos, rand);
                } finally {
                    ArclightCaptures.resetTickingBlock();
                }
            }
            if (hit.fluidTick()) {
                FluidState fluid = state.getFluidState();
                if (fluid.isRandomlyTicking()) {
                    fluid.randomTick(level, pos, rand);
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

    private static void pumpHostUntilDone(CompletableFuture<Void> waveDone) {
        boolean primary = io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
        Thread waiter = Thread.currentThread();
        waveDone.whenComplete((ignored, err) -> java.util.concurrent.locks.LockSupport.unpark(waiter));
        OwnerReadDemand.enterWaveDeferral();
        try {
            int spins = 0;
            long parkNanos = 50_000L;
            while (!waveDone.isDone()) {
                if (primary) {
                    boolean served = OwnerReadDemand.service();
                    OwnerHostEventDispatch.service();
                    io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                        .drainWorkerSupportQueueIfHost();
                    if (!waveDone.isDone()) {
                        if (served) {
                            spins = 0;
                            parkNanos = 50_000L;
                            Thread.onSpinWait();
                        } else if (++spins < 32) {
                            Thread.onSpinWait();
                        } else {
                            java.util.concurrent.locks.LockSupport.parkNanos(parkNanos);
                            if (parkNanos < 500_000L) {
                                parkNanos = Math.min(500_000L, parkNanos << 1);
                            }
                        }
                    }
                } else {
                    boolean served = OwnerReadDemand.serviceOwnedByCurrentThread();
                    if (!waveDone.isDone()) {
                        if (served) {
                            spins = 0;
                            parkNanos = 50_000L;
                            Thread.onSpinWait();
                        } else if (++spins < 32) {
                            Thread.onSpinWait();
                        } else {
                            java.util.concurrent.locks.LockSupport.parkNanos(parkNanos);
                            if (parkNanos < 500_000L) {
                                parkNanos = Math.min(500_000L, parkNanos << 1);
                            }
                        }
                    }
                }
            }
            waveDone.join();
            OwnerReadDemand.service();
            if (primary) {
                OwnerHostEventDispatch.service();
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                    .drainWorkerSupportQueueIfHost();
            }
        } finally {
            OwnerReadDemand.exitWaveDeferral();
        }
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

    /** Evicts one unloaded chunk's deterministic random-tick RNG stream so long-running worlds
     * do not retain streams for explored chunks after unload. */
    public static void evictChunk(ServerLevel level, long chunkPosLong) {
        if (level == null) {
            return;
        }
        var streams = RANDOM_STREAMS.get(level.dimension().location().toString());
        if (streams != null) {
            streams.remove(chunkPosLong);
        }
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
