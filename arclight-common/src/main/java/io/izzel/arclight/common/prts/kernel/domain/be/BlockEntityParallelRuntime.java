/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.be;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerRandomContext;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.graph.IncrementalGraphEngine;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.entity.SculkShriekerBlockEntity;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Production parallel runtime for block entities and device transfer networks.
 * Maintains an incremental 6-neighbor {@link IncrementalGraphEngine} per world so connected
 * container/hopper/furnace chains stay in one deterministic ordered component while independent
 * machines execute concurrently on the shared {@link WorkerPool}. Unknown third-party mod block
 * entities explicitly remain on {@code COMPAT_MAIN}, and any fault demotes that class automatically. */
public final class BlockEntityParallelRuntime {

    /** Bridge implemented by LevelChunk's ticker wrappers to expose the backing BlockEntity in O(1). */
    public interface TickerBridge {
        @Nullable
        BlockEntity prts$blockEntity();
    }

    /** Admission tier for block entity classes. */
    public enum Tier {
        PARALLEL_LOCAL,
        PARALLEL_DEVICE,
        COMPAT_MAIN
    }

    /** One runnable parallel ticker entry with its captured BlockEntityIdentity generation. */
    public record Entry(TickingBlockEntity ticker, BlockEntity blockEntity, BlockPos pos,
                        long posLong, long expectedGeneration, long networkComponentId) {
    }

    /** Per-component execution scope bound on a kernel worker thread while ticking BEs. */
    public static final class Scope {
        final ServerLevel level;
        final LongOpenHashSet exclusiveChunks;
        final LongOpenHashSet componentPositions;
        List<Runnable> deferredPostActions;

        Scope(ServerLevel level, LongOpenHashSet exclusiveChunks, LongOpenHashSet componentPositions) {
            this.level = level;
            this.exclusiveChunks = exclusiveChunks;
            this.componentPositions = componentPositions;
        }

        public boolean exclusivelyOwnsChunk(Level target, BlockPos pos) {
            if (target != this.level || pos == null) {
                return false;
            }
            return this.exclusiveChunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        }

        public boolean ownsDevicePosition(Level target, BlockPos pos) {
            if (target != this.level || pos == null) {
                return false;
            }
            long key = pos.asLong();
            if (this.componentPositions.contains(key)) {
                return true;
            }
            return this.exclusiveChunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        }

        public void deferPostAction(Runnable action) {
            if (this.deferredPostActions == null) {
                this.deferredPostActions = new ArrayList<>(4);
            }
            this.deferredPostActions.add(action);
        }

        void flushOnServerThread() {
            if (this.deferredPostActions != null) {
                for (int i = 0, n = this.deferredPostActions.size(); i < n; i++) {
                    this.deferredPostActions.get(i).run();
                }
                this.deferredPostActions.clear();
            }
        }
    }

    private static final class WorldGraphState {
        final String worldId;
        final IncrementalGraphEngine graph = new IncrementalGraphEngine();
        final ConcurrentHashMap<Long, Long> generations = new ConcurrentHashMap<>();
        final Set<Long> deviceNodes = ConcurrentHashMap.newKeySet();
        long lastComputedRevision = -1L;
        long ordinal;
        Map<Long, Long> cachedComponents = Map.of();

        WorldGraphState(String worldId) {
            this.worldId = worldId;
        }

        long bumpGeneration(long posLong) {
            return generations.merge(posLong, 1L, Long::sum);
        }

        long currentGeneration(long posLong) {
            return generations.getOrDefault(posLong, 0L);
        }

        void addDeviceNode(BlockPos pos) {
            long posLong = pos.asLong();
            if (!deviceNodes.add(posLong)) {
                return;
            }
            graph.addNode(posLong);
            for (Direction dir : Direction.values()) {
                long neighbor = pos.relative(dir).asLong();
                if (deviceNodes.contains(neighbor)) {
                    graph.addEdge(posLong, neighbor, 1L);
                }
            }
        }

        void removeDeviceNode(long posLong) {
            if (deviceNodes.remove(posLong)) {
                graph.removeNode(posLong);
            }
        }

        Map<Long, Long> components() {
            long rev = graph.topologyRevision();
            if (rev == lastComputedRevision) {
                return cachedComponents;
            }
            IncrementalGraphEngine.Identity id = graph.identity(
                IncrementalGraphEngine.GraphKind.DEVICE_TRANSFER_NETWORK,
                worldId, 1L, "devices", ++ordinal);
            long budget = Math.max(256L, deviceNodes.size() + 64L);
            IncrementalGraphEngine.Result res = graph.incremental(id, budget);
            if (res.computed()) {
                cachedComponents = res.componentByNode();
                lastComputedRevision = rev;
            }
            return cachedComponents;
        }
    }

    private static final int MIN_PARALLEL_BES = 8;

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

    private static final ClassValue<Tier> TIER_CACHE = new ClassValue<>() {
        @Override
        protected Tier computeValue(Class<?> type) {
            if (type == HopperBlockEntity.class || type == CrafterBlockEntity.class) {
                return Tier.PARALLEL_DEVICE;
            }
            if (type == AbstractFurnaceBlockEntity.class
                || AbstractFurnaceBlockEntity.class.isAssignableFrom(type)
                || type == BrewingStandBlockEntity.class
                || type == CampfireBlockEntity.class
                || type == EnchantingTableBlockEntity.class
                || type == BeaconBlockEntity.class
                || type == BellBlockEntity.class
                || type == SculkSensorBlockEntity.class
                || type == SculkCatalystBlockEntity.class
                || type == SculkShriekerBlockEntity.class
                || type == TheEndGatewayBlockEntity.class
                || type == DaylightDetectorBlockEntity.class
                || type == ConduitBlockEntity.class) {
                // Only admit vanilla Minecraft classes by default; mod subclasses stay COMPAT_MAIN.
                String pkg = type.getPackageName();
                if (pkg.startsWith("net.minecraft.")) {
                    return Tier.PARALLEL_LOCAL;
                }
            }
            return Tier.COMPAT_MAIN;
        }
    };

    private static final Set<Class<?>> DEMOTED_CLASSES = ConcurrentHashMap.newKeySet();
    private static final ConcurrentHashMap<String, WorldGraphState> WORLDS = new ConcurrentHashMap<>();
    private static final AtomicInteger NON_WORKER_SCOPES = new AtomicInteger();
    private static final ThreadLocal<Scope> FALLBACK_SCOPE = new ThreadLocal<>();

    private static final AtomicLong PARALLEL_WAVES = new AtomicLong();
    private static final AtomicLong PARALLEL_COMPONENTS = new AtomicLong();
    private static final AtomicLong PARALLEL_BES_EXECUTED = new AtomicLong();
    private static final AtomicLong COMPAT_BES_EXECUTED = new AtomicLong();
    private static final AtomicLong STALE_IDENTITY_REFUSED = new AtomicLong();
    private static final AtomicLong CIRCUIT_BREAKER_DEMOTIONS = new AtomicLong();

    private BlockEntityParallelRuntime() {
    }

    /** Evicts per-world device graph state when a dynamic world unloads. */
    public static void evictWorld(ServerLevel level) {
        if (level != null) {
            WORLDS.remove(level.dimension().location().toString());
        }
    }

    /** Returns the active BE parallel scope on this thread, or null outside a parallel BE wave. */
    public static Scope current() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return (Scope) wt.beParallelScope;
        }
        if (NON_WORKER_SCOPES.get() == 0) {
            return null;
        }
        return FALLBACK_SCOPE.get();
    }

    /** Whether the calling thread is inside a G2 parallel BE wave. */
    public static boolean active() {
        return current() != null;
    }

    /** Classifies one block entity class into its execution tier. */
    public static Tier tierOf(Class<?> beClass) {
        if (beClass == null || DEMOTED_CLASSES.contains(beClass)) {
            return Tier.COMPAT_MAIN;
        }
        return TIER_CACHE.get(beClass);
    }

    /** Whether a block entity participates in the 6-neighbor DEVICE_TRANSFER_NETWORK graph. */
    public static boolean isTransferDevice(BlockEntity be) {
        return be instanceof Container
            || be instanceof HopperBlockEntity
            || be instanceof AbstractFurnaceBlockEntity
            || be instanceof BrewingStandBlockEntity
            || be instanceof DispenserBlockEntity
            || be instanceof CrafterBlockEntity;
    }

    /** Records BE addition/replacement in the world's identity table and device graph. */
    public static void onBlockEntityAdded(Level level, BlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel) || be == null) {
            return;
        }
        WorldGraphState state = worldState(serverLevel);
        BlockPos pos = be.getBlockPos();
        state.bumpGeneration(pos.asLong());
        if (isTransferDevice(be)) {
            state.addDeviceNode(pos);
        }
    }

    /** Records BE removal in the world's identity table and device graph. */
    public static void onBlockEntityRemoved(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel) || pos == null) {
            return;
        }
        WorldGraphState state = worldState(serverLevel);
        long posLong = pos.asLong();
        state.bumpGeneration(posLong);
        state.removeDeviceNode(posLong);
    }

    /** Records bulk BE clearing during chunk unload. */
    public static void onChunkBlockEntitiesCleared(Level level, Collection<BlockPos> positions) {
        if (!(level instanceof ServerLevel serverLevel) || positions == null || positions.isEmpty()) {
            return;
        }
        WorldGraphState state = worldState(serverLevel);
        for (BlockPos pos : positions) {
            long posLong = pos.asLong();
            state.bumpGeneration(posLong);
            state.removeDeviceNode(posLong);
        }
    }

    /** Fast lock-free lookup of an already-materialized BlockEntity inside the active BE component. */
    @Nullable
    public static BlockEntity readComponentBlockEntity(Level level, BlockPos pos) {
        Scope scope = current();
        if (scope == null || !scope.ownsDevicePosition(level, pos)) {
            return null;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return null;
        }
        LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            return null;
        }
        return chunk.getBlockEntities().get(pos);
    }

    /** Partitions parallel BE entries into independent ordered components using device-graph ids
     * plus 2-block proximity so coupled hoppers/double-chests/furnaces never split across threads. */
    public static List<List<Entry>> partitionEntries(List<Entry> entries) {
        int n = entries.size();
        if (n == 0) {
            return List.of();
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        // 1. Merge entries sharing a DEVICE_TRANSFER_NETWORK component id
        Long2IntOpenHashMap netToFirst = new Long2IntOpenHashMap(Math.min(n, 256));
        netToFirst.defaultReturnValue(-1);
        // 2. Also merge entries within a 2-block neighborhood (covers double chests & adjacent hoppers)
        Long2IntOpenHashMap cellToFirst = new Long2IntOpenHashMap(Math.min(n, 256));
        cellToFirst.defaultReturnValue(-1);

        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            long netId = e.networkComponentId();
            if (netId != Long.MIN_VALUE) {
                int prev = netToFirst.putIfAbsent(netId, i);
                if (prev >= 0) {
                    union(parent, prev, i);
                }
            }
            BlockPos pos = e.pos();
            int bx = Math.floorDiv(pos.getX(), 3);
            int by = Math.floorDiv(pos.getY(), 3);
            int bz = Math.floorDiv(pos.getZ(), 3);
            long ownCell = BlockPos.asLong(bx, by, bz);
            int prevSame = cellToFirst.putIfAbsent(ownCell, i);
            if (prevSame >= 0) {
                union(parent, prevSame, i);
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        int neighbor = cellToFirst.get(BlockPos.asLong(bx + dx, by + dy, bz + dz));
                        if (neighbor >= 0) {
                            union(parent, neighbor, i);
                        }
                    }
                }
            }
        }

        int[] rootToGroup = new int[n];
        Arrays.fill(rootToGroup, -1);
        List<List<Entry>> groups = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int root = find(parent, i);
            int gIdx = rootToGroup[root];
            if (gIdx < 0) {
                gIdx = groups.size();
                rootToGroup[root] = gIdx;
                groups.add(new ArrayList<>(4));
            }
            groups.get(gIdx).add(entries.get(i));
        }
        return groups;
    }

    /** Executes ServerLevel's blockEntityTickers list using graph-partitioned parallel waves for
     * admitted vanilla BEs and server-thread execution for COMPAT_MAIN / unknown mod BEs.
     * Returns true when this runtime processed the entire list; false leaves vanilla iteration. */
    public static boolean runTickBlockEntities(ServerLevel level,
                                               List<TickingBlockEntity> blockEntityTickers,
                                               boolean runsNormally) {
        if (!KernelSettings.entityParallel() || level == null || active()) {
            return false;
        }
        int total = blockEntityTickers.size();
        if (total < MIN_PARALLEL_BES || !runsNormally) {
            return false;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() <= 1) {
            return false;
        }

        WorldGraphState state = worldState(level);
        Map<Long, Long> deviceComponents = null;

        List<Entry> parallelEntries = new ArrayList<>(total);
        List<TickingBlockEntity> compatTickers = new ArrayList<>(16);

        // Classify tickers in parallel when large (>=256) so DistanceManager/EntityManager
        // ticking-range checks scale across WorkerPool instead of blocking Server thread.
        int writeIdx = 0;
        if (total >= 256) {
            TickingBlockEntity[] snap = blockEntityTickers.toArray(new TickingBlockEntity[total]);
            var players = level.players();
            int rawPlayers = players.size();
            double[] playerX = new double[rawPlayers];
            double[] playerY = new double[rawPlayers];
            double[] playerZ = new double[rawPlayers];
            int alivePlayers = 0;
            for (int p = 0; p < rawPlayers; p++) {
                var sp = players.get(p);
                if (!sp.isSpectator() && sp.isAlive()) {
                    playerX[alivePlayers] = sp.getX();
                    playerY[alivePlayers] = sp.getY();
                    playerZ[alivePlayers] = sp.getZ();
                    alivePlayers++;
                }
            }
            final int finalAlivePlayers = alivePlayers;
            // 0 = removed, 1 = keep non-ticking/idle, 2 = compat ticking, 3 = parallel ticking
            byte[] flags = new byte[total];
            BlockEntity[] resolvedBes = new BlockEntity[total];
            pool.parallelFor(total, 64, (from, to) -> {
                long[] cacheKeys = new long[2048];
                byte[] cacheState = new byte[2048];
                for (int i = from; i < to; i++) {
                    TickingBlockEntity ticker = snap[i];
                    if (ticker == null || ticker.isRemoved()) {
                        continue;
                    }
                    BlockPos pos = ticker.getPos();
                    long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    int slot = (((int) chunkKey) ^ (((int) (chunkKey >>> 32)) * 31)) & 2047;
                    boolean ticking;
                    if (cacheKeys[slot] == chunkKey && cacheState[slot] != 0) {
                        ticking = cacheState[slot] == 1;
                    } else {
                        ticking = level.shouldTickBlocksAt(pos);
                        cacheKeys[slot] = chunkKey;
                        cacheState[slot] = (byte) (ticking ? 1 : 2);
                    }
                    if (!ticking) {
                        flags[i] = 1;
                        continue;
                    }
                    BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
                    if (be == null || be.isRemoved()) {
                        flags[i] = 2;
                    } else if (be.getClass() == net.minecraft.world.level.block.entity.SpawnerBlockEntity.class) {
                        var spawner = ((net.minecraft.world.level.block.entity.SpawnerBlockEntity) be).getSpawner();
                        if (spawner.getClass().getName().startsWith("net.minecraft.")
                            && (Object) spawner instanceof io.izzel.arclight.common.bridge.core.world.level.BaseSpawnerBridge sb) {
                            int range = sb.bridge$requiredPlayerRange();
                            if (!hasNearbyAlivePlayerFast(pos, range, playerX, playerY, playerZ, finalAlivePlayers)) {
                                flags[i] = 1;
                                continue;
                            }
                        }
                        flags[i] = 2;
                    } else if (tierOf(be.getClass()) == Tier.COMPAT_MAIN) {
                        flags[i] = 2;
                    } else {
                        resolvedBes[i] = be;
                        flags[i] = 3;
                    }
                }
            });
            for (int i = 0; i < total; i++) {
                byte f = flags[i];
                if (f == 0) {
                    continue;
                }
                TickingBlockEntity ticker = snap[i];
                blockEntityTickers.set(writeIdx++, ticker);
                if (f == 2) {
                    compatTickers.add(ticker);
                } else if (f == 3) {
                    if (deviceComponents == null) {
                        deviceComponents = state.components();
                    }
                    BlockPos pos = ticker.getPos();
                    long posLong = pos.asLong();
                    long netId = deviceComponents.getOrDefault(posLong, Long.MIN_VALUE);
                    parallelEntries.add(new Entry(ticker, resolvedBes[i], pos, posLong,
                        state.currentGeneration(posLong), netId));
                }
            }
        } else {
            long[] chunkCacheKeys = new long[256];
            byte[] chunkCacheState = new byte[256];
            for (int i = 0; i < total; i++) {
                TickingBlockEntity ticker = blockEntityTickers.get(i);
                if (ticker.isRemoved()) {
                    continue;
                }
                blockEntityTickers.set(writeIdx++, ticker);
                BlockPos pos = ticker.getPos();
                long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                int slot = (((int) chunkKey) ^ (((int) (chunkKey >>> 32)) * 31)) & 255;
                boolean ticking;
                if (chunkCacheKeys[slot] == chunkKey && chunkCacheState[slot] != 0) {
                    ticking = chunkCacheState[slot] == 1;
                } else {
                    ticking = level.shouldTickBlocksAt(pos);
                    chunkCacheKeys[slot] = chunkKey;
                    chunkCacheState[slot] = (byte) (ticking ? 1 : 2);
                }
                if (!ticking) {
                    continue;
                }
                BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
                if (be == null || be.isRemoved()) {
                    compatTickers.add(ticker);
                    continue;
                }
                Tier tier = tierOf(be.getClass());
                if (tier == Tier.COMPAT_MAIN) {
                    compatTickers.add(ticker);
                } else {
                    if (deviceComponents == null) {
                        deviceComponents = state.components();
                    }
                    long posLong = pos.asLong();
                    long netId = deviceComponents.getOrDefault(posLong, Long.MIN_VALUE);
                    parallelEntries.add(new Entry(ticker, be, pos, posLong,
                        state.currentGeneration(posLong), netId));
                }
            }
        }
        if (writeIdx < total) {
            blockEntityTickers.subList(writeIdx, total).clear();
        }

        if (parallelEntries.size() < MIN_PARALLEL_BES) {
            for (int i = 0, n = parallelEntries.size(); i < n; i++) {
                parallelEntries.get(i).ticker().tick();
            }
            for (int i = 0, n = compatTickers.size(); i < n; i++) {
                compatTickers.get(i).tick();
            }
            return true;
        }

        List<List<Entry>> components = partitionEntries(parallelEntries);
        if (components.size() <= 1) {
            for (int i = 0, n = parallelEntries.size(); i < n; i++) {
                parallelEntries.get(i).ticker().tick();
            }
            for (int i = 0, n = compatTickers.size(); i < n; i++) {
                compatTickers.get(i).tick();
            }
            return true;
        }

        int compCount = components.size();
        // Track which chunks are exclusively owned by a single component (including +/-1 neighbor halo)
        Long2IntOpenHashMap chunkTouchCount = new Long2IntOpenHashMap(compCount * 4);
        LongOpenHashSet[] compChunks = new LongOpenHashSet[compCount];
        LongOpenHashSet[] compPositions = new LongOpenHashSet[compCount];
        for (int i = 0; i < compCount; i++) {
            List<Entry> group = components.get(i);
            LongOpenHashSet touched = new LongOpenHashSet(4);
            LongOpenHashSet positions = new LongOpenHashSet(group.size() * 7);
            for (int j = 0, gn = group.size(); j < gn; j++) {
                BlockPos pos = group.get(j).pos();
                touched.add(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
                positions.add(pos.asLong());
                // Include 6 face-adjacent positions (container targets of hoppers/furnaces)
                for (Direction d : Direction.values()) {
                    BlockPos np = pos.relative(d);
                    positions.add(np.asLong());
                    touched.add(ChunkPos.asLong(np.getX() >> 4, np.getZ() >> 4));
                }
            }
            compChunks[i] = touched;
            compPositions[i] = positions;
            var it = touched.iterator();
            while (it.hasNext()) {
                chunkTouchCount.addTo(it.nextLong(), 1);
            }
        }

        Scope[] scopes = new Scope[compCount];
        for (int i = 0; i < compCount; i++) {
            LongOpenHashSet exclusive = new LongOpenHashSet(compChunks[i].size());
            var it = compChunks[i].iterator();
            while (it.hasNext()) {
                long ck = it.nextLong();
                if (chunkTouchCount.get(ck) == 1) {
                    exclusive.add(ck);
                }
            }
            scopes[i] = new Scope(level, exclusive, compPositions[i]);
        }

        List<TickingBlockEntity> retries = new ArrayList<>(4);
        String worldId = level.dimension().location().toString();
        AtomicInteger cursor = new AtomicInteger(0);
        AtomicInteger remaining = new AtomicInteger(compCount);
        CompletableFuture<Void> waveDone = new CompletableFuture<>();
        int workers = Math.min(pool.count(), compCount);
        int submitted = 0;
        for (int w = 0; w < workers; w++) {
            WorkerPool.GenericHandle h = pool.submitGeneric(ignored -> {
                int doneLocal = 0;
                int idx;
                while ((idx = cursor.getAndAdd(1)) < compCount) {
                    runComponentOnWorker(level, worldId, state, components.get(idx), scopes[idx],
                        retries);
                    doneLocal++;
                }
                if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                    waveDone.complete(null);
                }
            }, NO_CANCEL);
            if (h != null) {
                submitted++;
            }
        }
        if (submitted == 0) {
            for (int i = 0, n = parallelEntries.size(); i < n; i++) {
                parallelEntries.get(i).ticker().tick();
            }
        } else {
            if (!waveDone.isDone()) {
                pumpHostUntilDone(waveDone);
            }
            for (int i = 0; i < compCount; i++) {
                scopes[i].flushOnServerThread();
            }
            PARALLEL_WAVES.incrementAndGet();
            PARALLEL_COMPONENTS.addAndGet(compCount);
            PARALLEL_BES_EXECUTED.addAndGet(parallelEntries.size());
        }

        synchronized (retries) {
            for (int i = 0, n = retries.size(); i < n; i++) {
                TickingBlockEntity retry = retries.get(i);
                if (!retry.isRemoved()) {
                    retry.tick();
                }
            }
        }
        for (int i = 0, n = compatTickers.size(); i < n; i++) {
            TickingBlockEntity compat = compatTickers.get(i);
            if (!compat.isRemoved()) {
                compat.tick();
            }
        }
        COMPAT_BES_EXECUTED.addAndGet(compatTickers.size());
        return true;
    }

    private static void runComponentOnWorker(ServerLevel level, String worldId, WorldGraphState state,
                                             List<Entry> group, Scope scope,
                                             List<TickingBlockEntity> retries) {
        WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        Scope priorScope = bind(scope);
        boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
        long seedKey = group.get(0).posLong();
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease("be-component:" + seedKey);
        OwnerBodyMarker.enter();
        if (wt != null) {
            wt.chunkDemandActive = true;
        }
        OwnerRandomContext.enter(level, "be", seedKey);
        try {
            for (int i = 0, n = group.size(); i < n; i++) {
                Entry entry = group.get(i);
                if (entry.ticker().isRemoved() || entry.blockEntity().isRemoved()
                    || state.currentGeneration(entry.posLong()) != entry.expectedGeneration()) {
                    STALE_IDENTITY_REFUSED.incrementAndGet();
                    continue;
                }
                try {
                    entry.ticker().tick();
                } catch (Throwable fault) {
                    DEMOTED_CLASSES.add(entry.blockEntity().getClass());
                    CIRCUIT_BREAKER_DEMOTIONS.incrementAndGet();
                    synchronized (retries) {
                        retries.add(entry.ticker());
                    }
                }
            }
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

    private static boolean hasNearbyAlivePlayerFast(BlockPos pos, int range,
                                                    double[] px, double[] py, double[] pz, int count) {
        if (count == 0) {
            return false;
        }
        if (range < 0) {
            return true;
        }
        double x = pos.getX() + 0.5D;
        double y = pos.getY() + 0.5D;
        double z = pos.getZ() + 0.5D;
        double rangeSq = (double) range * (double) range;
        for (int i = 0; i < count; i++) {
            double dx = px[i] - x;
            double dx2 = dx * dx;
            if (dx2 >= rangeSq) {
                continue;
            }
            double dz = pz[i] - z;
            double d2 = dx2 + dz * dz;
            if (d2 >= rangeSq) {
                continue;
            }
            double dy = py[i] - y;
            if (d2 + dy * dy < rangeSq) {
                return true;
            }
        }
        return false;
    }

    private static WorldGraphState worldState(ServerLevel level) {
        String id = level.dimension().location().toString();
        return WORLDS.computeIfAbsent(id, WorldGraphState::new);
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

    private static void pumpHostUntilDone(CompletableFuture<Void> waveDone) {
        boolean primary = io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
        while (!waveDone.isDone()) {
            if (primary) {
                OwnerReadDemand.service();
                OwnerHostEventDispatch.service();
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                    .drainWorkerSupportQueueIfHost();
            }
            if (!waveDone.isDone()) {
                Thread.onSpinWait();
            }
        }
        waveDone.join();
        if (primary) {
            OwnerReadDemand.service();
            OwnerHostEventDispatch.service();
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .drainWorkerSupportQueueIfHost();
        }
    }

    private static Scope bind(Scope scope) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            Scope prior = (Scope) wt.beParallelScope;
            wt.beParallelScope = scope;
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
            wt.beParallelScope = prior;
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

    /** Exposes the world's live IncrementalGraphEngine for verification and metrics. */
    public static IncrementalGraphEngine deviceGraphFor(ServerLevel level) {
        return worldState(level).graph;
    }

    public static long parallelWaves() {
        return PARALLEL_WAVES.get();
    }

    public static long parallelComponents() {
        return PARALLEL_COMPONENTS.get();
    }

    public static long parallelBlockEntitiesExecuted() {
        return PARALLEL_BES_EXECUTED.get();
    }

    public static long compatBlockEntitiesExecuted() {
        return COMPAT_BES_EXECUTED.get();
    }

    public static long staleIdentityRefused() {
        return STALE_IDENTITY_REFUSED.get();
    }

    public static long circuitBreakerDemotions() {
        return CIRCUIT_BREAKER_DEMOTIONS.get();
    }

    public static void clearWorld(String worldId) {
        if (worldId != null) {
            WORLDS.remove(worldId);
        }
    }
}
