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
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.FungusBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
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

    /** Detached read-only snapshot of cloned 2048-byte {@link net.minecraft.world.level.chunk.DataLayer}
     * slices so worker threads can construct light and chunk packets without racing with the light engine. */
    public static final class ClonedLightSnapshot {
        private final ChunkPos chunkPos;
        private final net.minecraft.world.level.LevelHeightAccessor heightAccessor;
        private final int minLightSection;
        private final int lightSectionCount;
        private final java.util.BitSet skyMask;
        private final java.util.BitSet blockMask;
        private final net.minecraft.world.level.chunk.DataLayer[] skyLayers;
        private final net.minecraft.world.level.chunk.DataLayer[] blockLayers;

        private ClonedLightSnapshot(ChunkPos chunkPos,
                                    net.minecraft.world.level.LevelHeightAccessor heightAccessor,
                                    int minLightSection, int lightSectionCount,
                                    java.util.BitSet skyMask, java.util.BitSet blockMask,
                                    net.minecraft.world.level.chunk.DataLayer[] skyLayers,
                                    net.minecraft.world.level.chunk.DataLayer[] blockLayers) {
            this.chunkPos = chunkPos;
            this.heightAccessor = heightAccessor;
            this.minLightSection = minLightSection;
            this.lightSectionCount = lightSectionCount;
            this.skyMask = skyMask;
            this.blockMask = blockMask;
            this.skyLayers = skyLayers;
            this.blockLayers = blockLayers;
        }

        /** Captures cloned DataLayer copies for the requested light masks (null masks capture all sections). */
        public static ClonedLightSnapshot capture(ChunkPos chunkPos,
                                                  net.minecraft.world.level.LevelHeightAccessor heightAccessor,
                                                  net.minecraft.world.level.lighting.LevelLightEngine lightEngine,
                                                  java.util.BitSet skyMask,
                                                  java.util.BitSet blockMask) {
            int minSec = lightEngine.getMinLightSection();
            int count = lightEngine.getLightSectionCount();
            net.minecraft.world.level.chunk.DataLayer[] sky = new net.minecraft.world.level.chunk.DataLayer[count];
            net.minecraft.world.level.chunk.DataLayer[] blk = new net.minecraft.world.level.chunk.DataLayer[count];
            var skyListener = lightEngine.getLayerListener(net.minecraft.world.level.LightLayer.SKY);
            var blkListener = lightEngine.getLayerListener(net.minecraft.world.level.LightLayer.BLOCK);
            for (int i = 0; i < count; i++) {
                net.minecraft.core.SectionPos sp = null;
                if (skyMask == null || skyMask.get(i)) {
                    sp = net.minecraft.core.SectionPos.of(chunkPos, minSec + i);
                    net.minecraft.world.level.chunk.DataLayer dl = skyListener.getDataLayerData(sp);
                    if (dl != null) {
                        sky[i] = dl.isEmpty() ? new net.minecraft.world.level.chunk.DataLayer()
                            : new net.minecraft.world.level.chunk.DataLayer(Arrays.copyOf(dl.getData(), dl.getData().length));
                    }
                }
                if (blockMask == null || blockMask.get(i)) {
                    if (sp == null) {
                        sp = net.minecraft.core.SectionPos.of(chunkPos, minSec + i);
                    }
                    net.minecraft.world.level.chunk.DataLayer dl = blkListener.getDataLayerData(sp);
                    if (dl != null) {
                        blk[i] = dl.isEmpty() ? new net.minecraft.world.level.chunk.DataLayer()
                            : new net.minecraft.world.level.chunk.DataLayer(Arrays.copyOf(dl.getData(), dl.getData().length));
                    }
                }
            }
            return new ClonedLightSnapshot(chunkPos, heightAccessor, minSec, count,
                skyMask, blockMask, sky, blk);
        }

        /** Exposes the cloned light slices as a read-only {@link net.minecraft.world.level.lighting.LevelLightEngine}. */
        public net.minecraft.world.level.lighting.LevelLightEngine asDetachedEngine() {
            net.minecraft.world.level.chunk.LightChunkGetter getter =
                new net.minecraft.world.level.chunk.LightChunkGetter() {
                    @Override
                    public net.minecraft.world.level.chunk.LightChunk getChunkForLighting(int x, int z) {
                        return null;
                    }

                    @Override
                    public net.minecraft.world.level.BlockGetter getLevel() {
                        return heightAccessor instanceof net.minecraft.world.level.BlockGetter bg ? bg : null;
                    }
                };
            return new net.minecraft.world.level.lighting.LevelLightEngine(getter, false, false) {
                @Override
                public int getLightSectionCount() {
                    return lightSectionCount;
                }

                @Override
                public int getMinLightSection() {
                    return minLightSection;
                }

                @Override
                public net.minecraft.world.level.lighting.LayerLightEventListener getLayerListener(
                        net.minecraft.world.level.LightLayer layer) {
                    net.minecraft.world.level.chunk.DataLayer[] arr =
                        layer == net.minecraft.world.level.LightLayer.SKY ? skyLayers : blockLayers;
                    return new net.minecraft.world.level.lighting.LayerLightEventListener() {
                        @Override
                        public net.minecraft.world.level.chunk.DataLayer getDataLayerData(
                                net.minecraft.core.SectionPos pos) {
                            int idx = pos.y() - minLightSection;
                            return (idx >= 0 && idx < arr.length) ? arr[idx] : null;
                        }

                        @Override
                        public int getLightValue(BlockPos pos) {
                            return 0;
                        }

                        @Override
                        public void checkBlock(BlockPos pos) {
                        }

                        @Override
                        public boolean hasLightWork() {
                            return false;
                        }

                        @Override
                        public int runLightUpdates() {
                            return 0;
                        }

                        @Override
                        public void updateSectionStatus(net.minecraft.core.SectionPos pos, boolean isEmpty) {
                        }

                        @Override
                        public void setLightEnabled(ChunkPos pos, boolean enabled) {
                        }

                        @Override
                        public void propagateLightSources(ChunkPos pos) {
                        }
                    };
                }
            };
        }

        /** Constructs a ClientboundLightUpdatePacket purely from cloned byte[2048] slices. */
        public net.minecraft.network.protocol.game.ClientboundLightUpdatePacket buildLightPacket() {
            return new net.minecraft.network.protocol.game.ClientboundLightUpdatePacket(
                this.chunkPos, this.asDetachedEngine(), this.skyMask, this.blockMask);
        }
    }

    /** Immutable snapshot of one dirty ChunkHolder's pending block/light broadcast changes so
     * block-update and light-update packets can be constructed in parallel across WorkerPool. */
    public static final class BroadcastSnapshot {
        public final net.minecraft.server.level.ChunkHolder holder;
        public final LevelChunk chunk;
        public final ChunkPos chunkPos;
        public volatile net.minecraft.network.protocol.Packet<?> lightPacket;
        public final ClonedLightSnapshot lightSnapshot;
        public final List<net.minecraft.server.level.ServerPlayer> lightPlayers;
        public final List<net.minecraft.server.level.ServerPlayer> blockPlayers;
        public final it.unimi.dsi.fastutil.shorts.ShortSet[] sectionsSnap;
        public final net.minecraft.world.level.LevelHeightAccessor heightAccessor;
        public List<net.minecraft.network.protocol.Packet<?>> blockPackets;
        public List<BlockPos> bePositions;
        public List<BlockState> beStates;
        public net.minecraft.network.protocol.Packet<?>[] preparedBePackets;
        public boolean[] deferBeToHost;

        public BroadcastSnapshot(net.minecraft.server.level.ChunkHolder holder,
                                 LevelChunk chunk,
                                 ChunkPos chunkPos,
                                 net.minecraft.network.protocol.Packet<?> lightPacket,
                                 List<net.minecraft.server.level.ServerPlayer> lightPlayers,
                                 List<net.minecraft.server.level.ServerPlayer> blockPlayers,
                                 it.unimi.dsi.fastutil.shorts.ShortSet[] sectionsSnap,
                                 net.minecraft.world.level.LevelHeightAccessor heightAccessor) {
            this(holder, chunk, chunkPos, lightPacket, null, lightPlayers, blockPlayers, sectionsSnap, heightAccessor);
        }

        public BroadcastSnapshot(net.minecraft.server.level.ChunkHolder holder,
                                 LevelChunk chunk,
                                 ChunkPos chunkPos,
                                 net.minecraft.network.protocol.Packet<?> lightPacket,
                                 ClonedLightSnapshot lightSnapshot,
                                 List<net.minecraft.server.level.ServerPlayer> lightPlayers,
                                 List<net.minecraft.server.level.ServerPlayer> blockPlayers,
                                 it.unimi.dsi.fastutil.shorts.ShortSet[] sectionsSnap,
                                 net.minecraft.world.level.LevelHeightAccessor heightAccessor) {
            this.holder = holder;
            this.chunk = chunk;
            this.chunkPos = chunkPos;
            this.lightPacket = lightPacket;
            this.lightSnapshot = lightSnapshot;
            this.lightPlayers = lightPlayers;
            this.blockPlayers = blockPlayers;
            this.sectionsSnap = sectionsSnap;
            this.heightAccessor = heightAccessor;
        }

        /** Constructs light and block update packets purely from detached snapshots and chunk sections. */
        public void buildBlockPackets() {
            if (this.lightPacket == null && this.lightSnapshot != null
                && this.lightPlayers != null && !this.lightPlayers.isEmpty()) {
                this.lightPacket = this.lightSnapshot.buildLightPacket();
            }
            if (sectionsSnap == null || blockPlayers == null || blockPlayers.isEmpty()) {
                return;
            }
            List<net.minecraft.network.protocol.Packet<?>> packets = null;
            List<BlockPos> bePos = null;
            List<BlockState> beSt = null;
            for (int i = 0; i < sectionsSnap.length; i++) {
                it.unimi.dsi.fastutil.shorts.ShortSet shortSet = sectionsSnap[i];
                if (shortSet == null || shortSet.isEmpty()) {
                    continue;
                }
                int sectionY = heightAccessor.getSectionYFromSectionIndex(i);
                net.minecraft.core.SectionPos sectionPos = net.minecraft.core.SectionPos.of(chunkPos, sectionY);
                net.minecraft.world.level.chunk.LevelChunkSection section = chunk.getSection(i);
                if (packets == null) {
                    packets = new ArrayList<>(4);
                }
                if (shortSet.size() == 1) {
                    short packed = shortSet.iterator().nextShort();
                    BlockPos bp = sectionPos.relativeToBlockPos(packed);
                    BlockState bs = section.getBlockState(
                        net.minecraft.core.SectionPos.sectionRelativeX(packed),
                        net.minecraft.core.SectionPos.sectionRelativeY(packed),
                        net.minecraft.core.SectionPos.sectionRelativeZ(packed));
                    packets.add(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(bp, bs));
                    if (bs.hasBlockEntity()) {
                        if (bePos == null) {
                            bePos = new ArrayList<>(2);
                            beSt = new ArrayList<>(2);
                        }
                        bePos.add(bp);
                        beSt.add(bs);
                    }
                } else {
                    net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket packet =
                        new net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket(
                            sectionPos, shortSet, section);
                    packets.add(packet);
                    it.unimi.dsi.fastutil.shorts.ShortIterator it = shortSet.iterator();
                    while (it.hasNext()) {
                        short packed = it.nextShort();
                        BlockState bs = section.getBlockState(
                            net.minecraft.core.SectionPos.sectionRelativeX(packed),
                            net.minecraft.core.SectionPos.sectionRelativeY(packed),
                            net.minecraft.core.SectionPos.sectionRelativeZ(packed));
                        if (bs.hasBlockEntity()) {
                            if (bePos == null) {
                                bePos = new ArrayList<>(2);
                                beSt = new ArrayList<>(2);
                            }
                            bePos.add(sectionPos.relativeToBlockPos(packed));
                            beSt.add(bs);
                        }
                    }
                }
            }
            this.blockPackets = packets;
            this.bePositions = bePos;
            this.beStates = beSt;
            if (bePos != null && !bePos.isEmpty()) {
                prebuildBlockEntityUpdatePackets(bePos);
            }
        }

        private void prebuildBlockEntityUpdatePackets(List<BlockPos> bePos) {
            int count = bePos.size();
            net.minecraft.network.protocol.Packet<?>[] pkts = new net.minecraft.network.protocol.Packet<?>[count];
            boolean[] defer = new boolean[count];
            prebuildBlockEntityUpdatePackets(this.chunk.getLevel(), this.chunk.getBlockEntities(),
                bePos, pkts, defer);
            this.preparedBePackets = pkts;
            this.deferBeToHost = defer;
        }

        /** Pre-builds BE update packets from a loaded BE map without triggering chunk materialization. */
        public static void prebuildBlockEntityUpdatePackets(
                Level level, java.util.Map<BlockPos, BlockEntity> loadedBes,
                List<BlockPos> bePos, net.minecraft.network.protocol.Packet<?>[] pkts, boolean[] defer) {
            int count = bePos.size();
            WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread w ? w : null;
            boolean prevDemand = wt != null && wt.chunkDemandActive;
            Scope prevScope = null;
            boolean enteredScope = false;
            try {
                if (wt != null) {
                    wt.chunkDemandActive = true;
                }
                if (level instanceof ServerLevel sl) {
                    prevScope = bind(new Scope(sl, null, null, null, null));
                    enteredScope = true;
                }
                for (int i = 0; i < count; i++) {
                    BlockEntity be = loadedBes != null ? loadedBes.get(bePos.get(i)) : null;
                    if (be == null) {
                        defer[i] = true;
                        continue;
                    }
                    if (be.isRemoved()) {
                        continue;
                    }
                    try {
                        pkts[i] = be.getUpdatePacket();
                    } catch (Throwable ignored) {
                        pkts[i] = null;
                        defer[i] = true;
                    }
                }
            } finally {
                if (enteredScope) {
                    unbind(prevScope);
                }
                if (wt != null) {
                    wt.chunkDemandActive = prevDemand;
                    wt.clearChunkCache();
                }
            }
        }
    }

    /** Asynchronous handle for pre-launched broadcast packet construction. */
    public static final class BroadcastAsyncHandle {
        private static final BroadcastAsyncHandle COMPLETED = new BroadcastAsyncHandle(
            CompletableFuture.completedFuture(null), null);

        private final CompletableFuture<Void> done;
        private final java.util.concurrent.atomic.AtomicReference<Throwable> firstFailure;

        private BroadcastAsyncHandle(CompletableFuture<Void> done,
                                     java.util.concurrent.atomic.AtomicReference<Throwable> firstFailure) {
            this.done = done;
            this.firstFailure = firstFailure;
        }

        /** Awaits completion of all packet-encoding workers and rethrows any worker fault. */
        public void await() {
            if (done != null && !done.isDone()) {
                io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.awaitFuture(
                    done, false, false, null);
            }
            Throwable failure = firstFailure != null ? firstFailure.get() : null;
            if (failure != null) {
                if (failure instanceof RuntimeException re) {
                    throw re;
                }
                if (failure instanceof Error err) {
                    throw err;
                }
                throw new RuntimeException(failure);
            }
        }

        public boolean isDone() {
            return done == null || done.isDone();
        }
    }

    /** Launches block-update packet construction asynchronously on {@link WorkerPool} so it can
     * overlap read-only random-tick/spawner sampling without waiting behind FIFO queues. */
    public static BroadcastAsyncHandle startBroadcastPacketsAsync(WorkerPool pool,
                                                                  List<BroadcastSnapshot> snapshots) {
        int n = snapshots == null ? 0 : snapshots.size();
        if (n == 0) {
            return BroadcastAsyncHandle.COMPLETED;
        }
        if (n < 4 || pool == null || !pool.accepting() || pool.count() < 2) {
            for (int i = 0; i < n; i++) {
                snapshots.get(i).buildBlockPackets();
            }
            return BroadcastAsyncHandle.COMPLETED;
        }
        int grain = Math.max(2, (n + pool.count() * 2 - 1) / (pool.count() * 2));
        int slices = (n + grain - 1) / grain;
        AtomicInteger cursor = new AtomicInteger(0);
        AtomicInteger remaining = new AtomicInteger(slices);
        CompletableFuture<Void> done = new CompletableFuture<>();
        java.util.concurrent.atomic.AtomicReference<Throwable> firstFailure =
            new java.util.concurrent.atomic.AtomicReference<>();
        Runnable drain = () -> {
            int s;
            while ((s = cursor.getAndIncrement()) < slices) {
                try {
                    int from = s * grain;
                    int to = Math.min(n, from + grain);
                    for (int i = from; i < to; i++) {
                        snapshots.get(i).buildBlockPackets();
                    }
                } catch (Throwable fault) {
                    firstFailure.compareAndSet(null, fault);
                } finally {
                    if (remaining.decrementAndGet() == 0) {
                        done.complete(null);
                    }
                }
            }
        };
        boolean onWorker = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread;
        boolean workerOnly = !onWorker && !WorkerPool.hostStealParallelWorkEnabled();
        int workers = Math.min(pool.count(), workerOnly ? slices : Math.max(1, slices - 1));
        int submitted = pool.submitFastFanout(workers, drain);
        if (!workerOnly || submitted == 0) {
            drain.run();
        }
        return new BroadcastAsyncHandle(done, firstFailure);
    }

    /** Constructs block-update packets for a batch of dirty chunk snapshots in parallel via
     * lock-free {@link WorkerPool#submitFastFanout}. */
    public static void buildBroadcastPacketsParallel(WorkerPool pool, List<BroadcastSnapshot> snapshots) {
        startBroadcastPacketsAsync(pool, snapshots).await();
    }

    /** Bridge on ChunkHolder exposing dirty-broadcast state, enqueue latch, and live broadcast chunk. */
    public interface DirtyBroadcastBridge {
        boolean prts$isDirtyBroadcast();

        LevelChunk prts$peekTickingChunk();

        void prts$clearBroadcastEnqueue();

        boolean prts$tryRequeueDirtyBroadcast();

        LevelChunk prts$resolveBroadcastChunk();

        default BroadcastSnapshot prts$captureBroadcastSnapshot(LevelChunk chunk) {
            return null;
        }

        default void prts$sendPreparedBroadcast(BroadcastSnapshot snapshot) {
        }

        default long prts$lightRevision() {
            return 0L;
        }

        default long prts$blockRevision() {
            return 0L;
        }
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


    private static final int MIN_PARALLEL_TICKS = 8;
    private static final int FLUID_ISLAND_MERGE_RADIUS = 2;
    private static final int BLOCK_ISLAND_MERGE_RADIUS = 3;

    private static final ClassValue<Boolean> VANILLA_TYPE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return type.getName().startsWith("net.minecraft.");
        }
    };

    static boolean isVanillaTickType(Object type) {
        return type != null && VANILLA_TYPE.get(type.getClass());
    }

    private static boolean touchesModdedDispenserTarget(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            return true;
        }
        Direction facing = chunk.getBlockState(pos).getOptionalValue(DispenserBlock.FACING).orElse(null);
        if (facing == null) {
            return false;
        }
        BlockPos target = pos.relative(facing);
        int tcx = target.getX() >> 4;
        int tcz = target.getZ() >> 4;
        LevelChunk targetChunk = (tcx == (pos.getX() >> 4) && tcz == (pos.getZ() >> 4))
            ? chunk : level.getChunkSource().getChunkNow(tcx, tcz);
        if (targetChunk == null) {
            return true;
        }
        BlockState state = targetChunk.getBlockState(target);
        if (!state.isAir() && !state.getBlock().getClass().getName().startsWith("net.minecraft.")) {
            return true;
        }
        BlockEntity be = targetChunk.getBlockEntities().get(target);
        return be != null && !be.getClass().getName().startsWith("net.minecraft.");
    }

    private static <T> void runSequentialTicks(List<ScheduledTick<T>> ticks, BiConsumer<BlockPos, T> ticker) {
        if (ticks == null || ticks.isEmpty()) {
            return;
        }
        for (int i = 0, n = ticks.size(); i < n; i++) {
            ScheduledTick<T> t = ticks.get(i);
            ticker.accept(t.pos(), t.type());
        }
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

    static final GenericCancel NO_CANCEL = new GenericCancel() {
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
    private static final ConcurrentHashMap<String, SharedBlockMutex> WORLD_MUTEXES = new ConcurrentHashMap<>();
    static final ConcurrentHashMap<String, io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream>> RANDOM_STREAMS =
        new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, RedstoneWavefront> WAVEFRONTS = new ConcurrentHashMap<>();

    private static final AtomicLong SCHEDULED_WAVES_PARALLEL = new AtomicLong();
    private static final AtomicLong SCHEDULED_ISLANDS_EXECUTED = new AtomicLong();
    private static final AtomicLong SCHEDULED_TICKS_EXECUTED = new AtomicLong();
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
        List<ScheduledTick<T>> modAdjacentVanillaTicks = null;
        List<ScheduledTick<T>> modTicks = null;
        ScheduledTick<T> polled;
        while ((polled = toRunThisTick.poll()) != null) {
            alreadyRunThisTick.add(polled);
            if (isVanillaTickType(polled.type())) {
                if (!fluid && polled.type() instanceof DispenserBlock
                    && touchesModdedDispenserTarget(level, polled.pos())) {
                    if (modAdjacentVanillaTicks == null) {
                        modAdjacentVanillaTicks = new ArrayList<>(4);
                    }
                    modAdjacentVanillaTicks.add(polled);
                } else {
                    drained.add(polled);
                }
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
            runSequentialTicks(modAdjacentVanillaTicks, ticker);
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
            runSequentialTicks(modAdjacentVanillaTicks, ticker);
            runModTicksOnHost(level, fluid, modTicks, ticker);
            return true;
        }
        if (islands.size() == 1 && megaFluidTicks == null) {
            for (int i = 0; i < vanillaTotal; i++) {
                ScheduledTick<T> t = drained.get(i);
                ticker.accept(t.pos(), t.type());
            }
            runSequentialTicks(modAdjacentVanillaTicks, ticker);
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
        int submitted = workers <= 0 ? 0 : pool.submitFastFanout(workers, () -> {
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
        });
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
            runSequentialTicks(modAdjacentVanillaTicks, ticker);
            runModTicksOnHost(level, fluid, modTicks, ticker);
            return true;
        }

        if (!waveDone.isDone()) {
            io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.awaitFuture(
                waveDone, true, true, null);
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
        runSequentialTicks(modAdjacentVanillaTicks, ticker);
        runModTicksOnHost(level, fluid, modTicks, ticker);
        return true;
    }

    /** True when {@code (blockX, blockZ)} lies in {@code [2..13] x [2..13]} of its chunk, so a
     * 1-block fluid write stays in {@code [1..14]} and its 1-block neighbor notify never leaves the chunk. */
    static boolean isInteriorFluidCoord(int blockX, int blockZ) {
        int lx = blockX & 15;
        int lz = blockZ & 15;
        return lx >= 2 && lx <= 13 && lz >= 2 && lz <= 13;
    }

    /** Breaks giant fluid mega-islands into conflict-free spatial DAG waves: radius-1 waves for
     * strict chunk-interior ticks ([2..13] x [2..13], zero cross-chunk writes or neighbor notifies)
     * plus radius-2 waves for outer 2-block border ticks. */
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
            long key = ChunkPos.asLong(x >> 4, z >> 4);
            if (isInteriorFluidCoord(x, z)) {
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
            totalIslands += runFluidChunkDag(level, ownerTicks, interiorByChunk, ticker, pool, 1);
        }
        if (borderByChunk != null && !borderByChunk.isEmpty()) {
            if (borderTickCount >= 16 && borderByChunk.size() >= 2) {
                totalIslands += runFluidChunkDag(level, ownerTicks, borderByChunk, ticker, pool, 2);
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
    private static <T> int runFluidChunkDag(
            ServerLevel level, LevelTicks<T> ownerTicks,
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<ScheduledTick<T>>> byChunk,
            BiConsumer<BlockPos, T> ticker, WorkerPool pool, int conflictRadius) {
        int chunkCount = byChunk.size();
        if (chunkCount == 0) {
            return 0;
        }
        if (chunkCount == 1 || !pool.accepting() || pool.count() <= 1) {
            var chunkIt = it.unimi.dsi.fastutil.longs.Long2ObjectMaps.fastIterator(byChunk);
            while (chunkIt.hasNext()) {
                List<ScheduledTick<T>> list = chunkIt.next().getValue();
                for (int i = 0, n = list.size(); i < n; i++) {
                    ScheduledTick<T> t = list.get(i);
                    ticker.accept(t.pos(), t.type());
                }
            }
            return chunkCount;
        }
        String worldId = level.dimension().location().toString();
        Island<T>[] passIslands = new Island[chunkCount];
        long[] chunkKeys = new long[chunkCount];
        int[] weights = new int[chunkCount];
        Scope[] scopes = new Scope[chunkCount];
        Throwable[] failures = new Throwable[chunkCount];
        int boxRadius = Math.max(0, conflictRadius - 1);
        int idx = 0;
        var fit = it.unimi.dsi.fastutil.longs.Long2ObjectMaps.fastIterator(byChunk);
        while (fit.hasNext()) {
            var entry = fit.next();
            long ck = entry.getLongKey();
            List<ScheduledTick<T>> ticks = entry.getValue();
            chunkKeys[idx] = ck;
            weights[idx] = ticks.size();
            passIslands[idx] = new Island<>(idx, ticks, null, ck);
            scopes[idx] = new Scope(level, SharedBlockMutex.Owner.REDSTONE,
                ChunkPos.getX(ck), ChunkPos.getZ(ck), boxRadius,
                ownerTicks, (List<ScheduledTick<?>>) (List<?>) ticks);
            idx++;
        }
        io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler.Graph graph =
            io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler.Graph
                .buildChunkNeighborhood(chunkKeys, weights, conflictRadius);
        // Keep allowHostSteal=false so primary server thread never binds a worker Scope while pumping.
        io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler.execute(
            pool,
            graph,
            slot -> {
                WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
                boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
                boolean enteredPermit = !OwnerUnitPermit.authorized();
                boolean enteredBody = !OwnerBodyMarker.active();
                if (enteredPermit) {
                    OwnerUnitPermit.enter(worldId);
                    OwnerUnitPermit.bindLease("fluid-dag:" + worldId);
                }
                if (enteredBody) {
                    OwnerBodyMarker.enter();
                }
                if (wt != null) {
                    wt.chunkDemandActive = true;
                }
                try {
                    runIslandBody(level, "fluid_tick", passIslands[slot], scopes[slot], ticker, failures, slot);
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
                }
            },
            true,
            false);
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
        return chunkCount;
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
                try {
                    ticker.accept(tick.pos(), tick.type());
                } catch (OwnerReadDemand.ColdChunkPendingSignal ignored) {
                    // Cold chunk read deferred without blocking host; continue remaining ticks in island.
                } catch (Throwable thrown) {
                    if (OwnerReadDemand.unwrapColdChunkPending(thrown) != null) {
                        continue;
                    }
                    failures[index] = thrown;
                    return;
                }
            }
        } catch (Throwable thrown) {
            if (OwnerReadDemand.unwrapColdChunkPending(thrown) == null) {
                failures[index] = thrown;
            }
        } finally {
            OwnerRandomContext.exit();
            unbind(priorScope);
        }
    }

    /** Opens a random-tick collection batch for ServerChunkCache.tickChunks when parallel is enabled. */
    public static boolean beginRandomTickBatch(ServerLevel level) {
        return TickRandomBatchRuntime.beginRandomTickBatch(level);
    }

    /** Enqueues a chunk into the active random-tick batch instead of running tickChunk serially. */
    public static boolean enqueueRandomTickChunk(ServerLevel level, LevelChunk chunk, int randomTickSpeed) {
        return TickRandomBatchRuntime.enqueueRandomTickChunk(level, chunk, randomTickSpeed);
    }

    /** Handle for an asynchronously launched read-only random-tick sampling wave overlapped with NaturalSpawner. */
    public static final class PreparedRandomBatch {
        final ServerLevel level;
        final String worldId;
        final TickRandomBatchRuntime.ChunkSample[] samples;
        final int count;
        final CompletableFuture<Void> samplingDone;
        final java.util.function.BooleanSupplier stealer;
        volatile TickRandomBatchRuntime.PrebuiltRandomDag prebuiltDag;

        PreparedRandomBatch(ServerLevel level, String worldId, TickRandomBatchRuntime.ChunkSample[] samples, int count,
                            CompletableFuture<Void> samplingDone,
                            java.util.function.BooleanSupplier stealer) {
            this.level = level;
            this.worldId = worldId;
            this.samples = samples;
            this.count = count;
            this.samplingDone = samplingDone;
            this.stealer = stealer;
        }

        /** Returns a lock-free read-only slice stealer so the host can help sample while awaiting spawn waves. */
        public java.util.function.BooleanSupplier stealer() {
            return this.stealer;
        }
    }

    /** Launches the read-only random-tick sampling pass asynchronously so it overlaps with
     * NaturalSpawner.finishSpawnBatch before the 9-color mutation waves run. */
    public static PreparedRandomBatch startRandomTickSamplingAsync(ServerLevel level) {
        return TickRandomBatchRuntime.startRandomTickSamplingAsync(level);
    }

    /** Joins an overlapped sampling pass and runs the 9-color parallel random-tick mutation waves. */
    public static void finishPreparedRandomTickBatch(ServerLevel level, PreparedRandomBatch prepared) {
        TickRandomBatchRuntime.finishPreparedRandomTickBatch(level, prepared);
    }

    /** Executes the collected random-tick batch in parallel across WorkerPool when enabled. */
    public static void finishRandomTickBatch(ServerLevel level) {
        TickRandomBatchRuntime.finishRandomTickBatch(level);
    }

    static Scope bind(Scope scope) {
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

    static void unbind(Scope prior) {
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

    static void rethrow(Throwable t) {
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
        return TickRandomBatchRuntime.randomBatchesParallel();
    }

    public static long randomHitsParallel() {
        return TickRandomBatchRuntime.randomHitsParallel();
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
