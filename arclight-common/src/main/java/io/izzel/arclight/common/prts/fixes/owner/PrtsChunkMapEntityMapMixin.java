/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentInt2ObjectMap;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.ObjectLists;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.PlayerMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Replaces ChunkMap.entityMap with a ConcurrentInt2ObjectMap after construction to stay CME-free
 * under worker unregisters, indexes trackers in a 64x64 spatial grid for O(local) move, tick, and
 * spawning player lookups, coalesces duplicate sub-section moves, and skips empty-world ticks. */
@Mixin(ChunkMap.class)
public abstract class PrtsChunkMapEntityMapMixin implements SpatialTrackerGrid.SpatialTrackerBridge {

    @Shadow
    @Final
    @Mutable
    private Int2ObjectMap<ChunkMap.TrackedEntity> entityMap;

    @Shadow
    @Final
    ServerLevel level;

    @Shadow
    @Final
    private PlayerMap playerMap;

    @Shadow
    private int serverViewDistance;

    @Shadow
    public abstract net.minecraft.server.level.DistanceManager getDistanceManager();

    @Shadow
    @Final
    private Long2ObjectLinkedOpenHashMap<ChunkHolder> updatingChunkMap;

    @Shadow
    private volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleChunkMap;

    @Shadow
    private void updateChunkTracking(ServerPlayer player) {
        throw new AssertionError();
    }

    @Shadow
    private int getPlayerViewDistance(ServerPlayer player) {
        throw new AssertionError();
    }

    @Override
    public boolean prts$anyPlayerCloseForSpawning(ChunkPos pos) {
        return this.anyPlayerCloseEnoughForSpawning(pos);
    }

    @Shadow
    abstract List<ServerPlayer> getPlayersCloseForSpawning(ChunkPos pos);

    @Override
    public List<ServerPlayer> prts$playersCloseForSpawning(ChunkPos pos) {
        return this.getPlayersCloseForSpawning(pos);
    }

    @Shadow
    private boolean playerIsCloseEnoughForSpawning(ServerPlayer player, ChunkPos chunkPos) {
        throw new AssertionError();
    }

    @Shadow
    private static void markChunkPendingToSend(ServerPlayer player, net.minecraft.world.level.chunk.LevelChunk chunk) {
        throw new AssertionError();
    }

    @Unique
    private final SpatialTrackerGrid prts$trackerGrid = new SpatialTrackerGrid();

    @Unique
    private final Object prts$tickingLock = new Object();

    @Unique
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap prts$tickingPosToIdx =
        new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(1024);

    @Unique
    private ChunkHolder[] prts$tickingArr = new ChunkHolder[1024];

    @Unique
    private int prts$tickingSize;

    @Unique
    private volatile ChunkHolder[] prts$tickingHoldersSnap;

    @Unique
    private final ConcurrentLinkedQueue<ChunkHolder> prts$dirtyBroadcastHolders =
        new ConcurrentLinkedQueue<>();

    @Unique
    private volatile Runnable prts$pendingSerialTrackingFlush;

    @Override
    public void prts$enqueueDirtyHolder(ChunkHolder holder) {
        this.prts$dirtyBroadcastHolders.add(holder);
    }

    @Override
    public ConcurrentLinkedQueue<ChunkHolder> prts$dirtyBroadcastHolders() {
        return this.prts$dirtyBroadcastHolders;
    }

    @Override
    public SpatialTrackerGrid prts$trackerGrid() {
        return this.prts$trackerGrid;
    }

    @Override
    public Iterable<ChunkHolder> prts$tickingHolders() {
        return java.util.Arrays.asList(this.prts$tickingHoldersArray());
    }

    @Override
    public ChunkHolder[] prts$tickingHoldersArray() {
        ChunkHolder[] snap = this.prts$tickingHoldersSnap;
        if (snap != null) {
            return snap;
        }
        ChunkHolder[] built;
        synchronized (this.prts$tickingLock) {
            built = java.util.Arrays.copyOf(this.prts$tickingArr, this.prts$tickingSize);
        }
        this.prts$tickingHoldersSnap = built;
        return built;
    }

    @Inject(method = "onFullChunkStatusChange", at = @At("HEAD"))
    private void prts$trackTickingHolderStatus(ChunkPos pos, FullChunkStatus status, CallbackInfo ci) {
        long key = pos.toLong();
        if (status.isOrAfter(FullChunkStatus.BLOCK_TICKING)) {
            ChunkHolder holder = this.visibleChunkMap.get(key);
            if (holder == null) {
                holder = this.updatingChunkMap.get(key);
            }
            if (holder != null) {
                synchronized (this.prts$tickingLock) {
                    int idx = this.prts$tickingPosToIdx.getOrDefault(key, -1);
                    if (idx >= 0) {
                        if (this.prts$tickingArr[idx] != holder) {
                            this.prts$tickingArr[idx] = holder;
                            this.prts$tickingHoldersSnap = null;
                        }
                    } else {
                        int sz = this.prts$tickingSize;
                        if (sz == this.prts$tickingArr.length) {
                            this.prts$tickingArr = java.util.Arrays.copyOf(this.prts$tickingArr, sz << 1);
                        }
                        this.prts$tickingArr[sz] = holder;
                        this.prts$tickingPosToIdx.put(key, sz);
                        this.prts$tickingSize = sz + 1;
                        this.prts$tickingHoldersSnap = null;
                    }
                }
            }
        } else {
            this.prts$removeTickingHolder(key);
        }
    }

    @Inject(method = "scheduleUnload", at = @At("HEAD"))
    private void prts$untrackUnloadedHolder(long chunkPos, ChunkHolder holder, CallbackInfo ci) {
        this.prts$removeTickingHolder(chunkPos);
    }

    @Unique
    private void prts$removeTickingHolder(long key) {
        synchronized (this.prts$tickingLock) {
            int idx = this.prts$tickingPosToIdx.getOrDefault(key, -1);
            if (idx < 0) {
                return;
            }
            this.prts$tickingPosToIdx.remove(key);
            int last = --this.prts$tickingSize;
            if (idx != last) {
                ChunkHolder moved = this.prts$tickingArr[last];
                this.prts$tickingArr[idx] = moved;
                this.prts$tickingPosToIdx.put(moved.getPos().toLong(), idx);
            }
            this.prts$tickingArr[last] = null;
            this.prts$tickingHoldersSnap = null;
        }
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$concurrentEntityMap(CallbackInfo ci) {
        ConcurrentInt2ObjectMap<ChunkMap.TrackedEntity> concurrent = new ConcurrentInt2ObjectMap<>();
        if (this.entityMap != null && !this.entityMap.isEmpty()) {
            concurrent.putAll(this.entityMap);
        }
        this.entityMap = concurrent;
    }

    @Inject(method = "addEntity", at = @At("RETURN"))
    private void prts$indexAddedEntity(Entity entity, CallbackInfo ci) {
        ChunkMap.TrackedEntity tracker = this.entityMap.get(entity.getId());
        if (tracker != null) {
            int rawRange = entity.getType().clientTrackingRange() * 16;
            int scaled = this.level.getServer().getScaledTrackingDistance(rawRange);
            this.prts$trackerGrid.add(entity, tracker, scaled, this.serverViewDistance);
        }
    }

    @Inject(method = "removeEntity", at = @At("HEAD"))
    private void prts$unindexRemovedEntity(Entity entity, CallbackInfo ci) {
        this.prts$trackerGrid.remove(entity.getId());
    }

    @Override
    public java.util.concurrent.CompletableFuture<Void> prts$startParallelTrackingAsync() {
        if (this.level.players().isEmpty() && this.playerMap.getAllPlayers().isEmpty()) {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
        if (!KernelSettings.entityParallel() || this.entityMap.size() < 256) {
            return null;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() < 10) {
            return null;
        }
        for (ServerPlayer player : this.playerMap.getAllPlayers()) {
            this.prts$updateChunkTrackingIfMoved(player);
        }
        Object[] trackers = this.entityMap instanceof ConcurrentInt2ObjectMap<ChunkMap.TrackedEntity> cm
            ? cm.snapshotArray()
            : this.entityMap.values().toArray();
        List<ServerPlayer> allPlayers = this.level.players();
        int viewDist = this.serverViewDistance;
        long gameTime = this.level.getGameTime();
        List<ServerPlayer> movedList = null;
        for (int i = 0, n = allPlayers.size(); i < n; i++) {
            ServerPlayer sp = allPlayers.get(i);
            ChunkMap.TrackedEntity pTracker = this.entityMap.get(sp.getId());
            boolean pMoved = false;
            if ((Object) pTracker instanceof SpatialTrackerGrid.TrackedEntityBridge pb) {
                SectionPos oldP = pb.prts$lastSectionPos();
                int px = sp.getBlockX() >> 4;
                int py = sp.getBlockY() >> 4;
                int pz = sp.getBlockZ() >> 4;
                if (oldP == null || oldP.x() != px || oldP.y() != py || oldP.z() != pz) {
                    pMoved = true;
                }
            }
            if (this.prts$trackerGrid.consumePlayerMoved(sp, gameTime, 16.0D) || pMoved) {
                this.prts$trackerGrid.syncEntity(sp, viewDist);
                if (movedList == null) {
                    movedList = new ArrayList<>(16);
                }
                movedList.add(sp);
            }
        }
        final int movedCount = movedList == null ? 0 : movedList.size();
        final ServerPlayer[] movedArr = movedCount == 0 ? null : movedList.toArray(new ServerPlayer[0]);
        final int[] movedBx = movedCount == 0 ? null : new int[movedCount];
        final int[] movedBz = movedCount == 0 ? null : new int[movedCount];
        for (int m = 0; m < movedCount; m++) {
            movedBx[m] = movedArr[m].getBlockX();
            movedBz[m] = movedArr[m].getBlockZ();
        }
        this.prts$pendingSerialTrackingFlush = null;
        WorkerPool.GenericHandle handle = pool.submitGeneric(
            ignored -> {
                ConcurrentLinkedQueue<ChunkMap.TrackedEntity> deferred =
                    this.prts$runParallelTrackingStage(pool, trackers, viewDist,
                        movedCount, movedArr, movedBx, movedBz);
                if (!deferred.isEmpty()) {
                    this.prts$pendingSerialTrackingFlush = () ->
                        this.prts$flushSerialDeferredTracking(deferred, allPlayers, viewDist,
                            movedCount, movedArr, movedBx, movedBz);
                }
            },
            new io.izzel.arclight.common.prts.kernel.generic.GenericCancel() {
                @Override
                public boolean cancelled() {
                    return false;
                }

                @Override
                public boolean cancel() {
                    return false;
                }
            });
        return handle == null ? null : handle.future();
    }

    @Override
    public void prts$finishParallelTracking() {
        Runnable flush = this.prts$pendingSerialTrackingFlush;
        if (flush != null) {
            this.prts$pendingSerialTrackingFlush = null;
            flush.run();
        }
    }

    @Unique
    private ConcurrentLinkedQueue<ChunkMap.TrackedEntity> prts$runParallelTrackingStage(
            WorkerPool pool, Object[] trackers, int viewDist, int movedCount,
            ServerPlayer[] movedArr, int[] movedBx, int[] movedBz) {
        int count = trackers.length;
        int viewBlocks = Math.max(2, viewDist) * 16;
        int checkRange = viewBlocks + 32;
        String worldId = this.level.dimension().location().toString();
        net.minecraft.server.level.DistanceManager distanceMgr = this.getDistanceManager();
        ConcurrentLinkedQueue<ChunkMap.TrackedEntity> serialDeferred = new ConcurrentLinkedQueue<>();
        SpatialTrackerGrid.MovedPlayerGrid movedGrid =
            SpatialTrackerGrid.MovedPlayerGrid.build(movedArr, movedBx, movedBz, movedCount);

        pool.parallelFor(count, 64, (from, to) -> {
            boolean enteredPermit = !OwnerUnitPermit.authorized();
            boolean enteredBody = !OwnerBodyMarker.active();
            if (enteredPermit) {
                OwnerUnitPermit.enter(worldId);
                OwnerUnitPermit.bindLease("world-tick:" + worldId);
            }
            if (enteredBody) {
                OwnerBodyMarker.enter();
            }
            try {
                long[] rangeKeys = new long[256];
                byte[] rangeState = new byte[256];
                ServerPlayer[] outBuf = movedGrid != null ? new ServerPlayer[16] : null;
                for (int i = from; i < to; i++) {
                    ChunkMap.TrackedEntity tracker = (ChunkMap.TrackedEntity) trackers[i];
                    if (tracker == null) {
                        continue;
                    }
                    if (!((Object) tracker instanceof SpatialTrackerGrid.TrackedEntityBridge bridge)) {
                        serialDeferred.add(tracker);
                        continue;
                    }
                    Entity entity = bridge.prts$entity();
                    net.minecraft.server.level.ServerEntity se = bridge.prts$serverEntity();
                    if (entity == null || entity instanceof ItemFrame || entity instanceof ServerPlayer
                        || entity.isVehicle() || entity.isPassenger()
                        || ((Object) se instanceof SpatialTrackerGrid.ServerEntityPassengerBridge pb
                            && pb.prts$hasLastPassengers())) {
                        serialDeferred.add(tracker);
                        continue;
                    }
                    int bx = entity.getBlockX();
                    int by = entity.getBlockY();
                    int bz = entity.getBlockZ();
                    int sx = bx >> 4;
                    int sy = by >> 4;
                    int sz = bz >> 4;
                    SectionPos oldPos = bridge.prts$lastSectionPos();
                    boolean moved = oldPos == null
                        || oldPos.x() != sx || oldPos.y() != sy || oldPos.z() != sz;
                    if (moved) {
                        this.prts$trackerGrid.syncEntity(entity, viewDist);
                        tracker.updatePlayers(this.prts$trackerGrid.collectNearPlayersAt(
                            bx, bz, viewBlocks));
                        bridge.prts$setLastSectionPos(SectionPos.of(sx, sy, sz));
                    } else if (movedCount > 0) {
                        java.util.Set<net.minecraft.server.network.ServerPlayerConnection> seen =
                            bridge.prts$seenBy();
                        if (movedGrid != null) {
                            movedGrid.updateTracker(tracker, entity, bx, bz, checkRange, seen, outBuf);
                        } else {
                            for (int m = 0; m < movedCount; m++) {
                                ServerPlayer mp = movedArr[m];
                                if (mp != entity && ((Math.abs(movedBx[m] - bx) <= checkRange
                                        && Math.abs(movedBz[m] - bz) <= checkRange)
                                    || seen.contains(mp.connection))) {
                                    tracker.updatePlayer(mp);
                                }
                            }
                        }
                    }
                    boolean send = moved;
                    if (!send) {
                        long ck = ChunkPos.asLong(sx, sz);
                        int rSlot = (((int) ck) ^ (((int) (ck >>> 32)) * 31)) & 255;
                        if (rangeKeys[rSlot] == ck && rangeState[rSlot] != 0) {
                            send = rangeState[rSlot] == 1;
                        } else {
                            send = distanceMgr.inEntityTickingRange(ck);
                            rangeKeys[rSlot] = ck;
                            rangeState[rSlot] = (byte) (send ? 1 : 2);
                        }
                    }
                    if (send) {
                        bridge.prts$serverEntity().sendChanges();
                    }
                }
            } finally {
                if (enteredBody) {
                    OwnerBodyMarker.exit();
                }
                if (enteredPermit) {
                    OwnerUnitPermit.exit();
                }
            }
        });
        return serialDeferred;
    }

    @Unique
    private void prts$flushSerialDeferredTracking(
            ConcurrentLinkedQueue<ChunkMap.TrackedEntity> serialDeferred, List<ServerPlayer> allPlayers,
            int viewDist, int movedCount, ServerPlayer[] movedArr, int[] movedBx, int[] movedBz) {
        int viewBlocks = Math.max(2, viewDist) * 16;
        int checkRange = viewBlocks + 32;
        net.minecraft.server.level.DistanceManager distanceMgr = this.getDistanceManager();
        for (ChunkMap.TrackedEntity tracker : serialDeferred) {
            if (!((Object) tracker instanceof SpatialTrackerGrid.TrackedEntityBridge bridge)) {
                continue;
            }
            Entity entity = bridge.prts$entity();
            if (entity == null) {
                continue;
            }
            SectionPos oldPos = bridge.prts$lastSectionPos();
            SectionPos newPos = SectionPos.of(entity);
            boolean moved = oldPos == null || !oldPos.equals(newPos);
            if (moved) {
                this.prts$trackerGrid.syncEntity(entity, viewDist);
                if (!entity.isVehicle()) {
                    tracker.updatePlayers(this.prts$trackerGrid.collectNearPlayersAt(
                        entity.getBlockX(), entity.getBlockZ(), viewBlocks));
                } else {
                    tracker.updatePlayers(allPlayers);
                }
                bridge.prts$setLastSectionPos(newPos);
            } else if (movedCount > 0) {
                int bx = entity.getBlockX();
                int bz = entity.getBlockZ();
                java.util.Set<net.minecraft.server.network.ServerPlayerConnection> seen =
                    bridge.prts$seenBy();
                for (int m = 0; m < movedCount; m++) {
                    ServerPlayer mp = movedArr[m];
                    if (mp != entity && ((Math.abs(movedBx[m] - bx) <= checkRange
                            && Math.abs(movedBz[m] - bz) <= checkRange)
                        || seen.contains(mp.connection))) {
                        tracker.updatePlayer(mp);
                    }
                }
            }
            if (moved || distanceMgr.inEntityTickingRange(newPos.chunk().toLong())) {
                bridge.prts$serverEntity().sendChanges();
            }
        }
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void prts$skipTrackingTickWhenNoPlayers(CallbackInfo ci) {
        if (this.level.players().isEmpty() && this.playerMap.getAllPlayers().isEmpty()) {
            ci.cancel();
            return;
        }
        if (!KernelSettings.entityParallel() || this.entityMap.size() < 256) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() <= 2) {
            return;
        }
        for (ServerPlayer player : this.playerMap.getAllPlayers()) {
            this.prts$updateChunkTrackingIfMoved(player);
        }
        Object[] trackers = this.entityMap instanceof ConcurrentInt2ObjectMap<ChunkMap.TrackedEntity> cm
            ? cm.snapshotArray()
            : this.entityMap.values().toArray();
        int viewDist = this.serverViewDistance;
        long gameTime = this.level.getGameTime();
        List<ServerPlayer> allPlayers = this.level.players();
        List<ServerPlayer> movedList = null;
        for (int i = 0, n = allPlayers.size(); i < n; i++) {
            ServerPlayer sp = allPlayers.get(i);
            ChunkMap.TrackedEntity pTracker = this.entityMap.get(sp.getId());
            boolean pMoved = false;
            if ((Object) pTracker instanceof SpatialTrackerGrid.TrackedEntityBridge pb) {
                SectionPos oldP = pb.prts$lastSectionPos();
                int px = sp.getBlockX() >> 4;
                int py = sp.getBlockY() >> 4;
                int pz = sp.getBlockZ() >> 4;
                if (oldP == null || oldP.x() != px || oldP.y() != py || oldP.z() != pz) {
                    pMoved = true;
                }
            }
            if (this.prts$trackerGrid.consumePlayerMoved(sp, gameTime, 16.0D) || pMoved) {
                this.prts$trackerGrid.syncEntity(sp, viewDist);
                if (movedList == null) {
                    movedList = new ArrayList<>(16);
                }
                movedList.add(sp);
            }
        }
        final int movedCount = movedList == null ? 0 : movedList.size();
        final ServerPlayer[] movedArr = movedCount == 0 ? null : movedList.toArray(new ServerPlayer[0]);
        final int[] movedBx = movedCount == 0 ? null : new int[movedCount];
        final int[] movedBz = movedCount == 0 ? null : new int[movedCount];
        for (int m = 0; m < movedCount; m++) {
            movedBx[m] = movedArr[m].getBlockX();
            movedBz[m] = movedArr[m].getBlockZ();
        }
        ConcurrentLinkedQueue<ChunkMap.TrackedEntity> deferred =
            this.prts$runParallelTrackingStage(pool, trackers, viewDist,
                movedCount, movedArr, movedBx, movedBz);
        if (!deferred.isEmpty()) {
            this.prts$flushSerialDeferredTracking(deferred, allPlayers, viewDist,
                movedCount, movedArr, movedBx, movedBz);
        }
        ci.cancel();
    }

    @Unique
    private void prts$updateChunkTrackingIfMoved(ServerPlayer player) {
        net.minecraft.server.level.ChunkTrackingView view = player.getChunkTrackingView();
        if (view instanceof net.minecraft.server.level.ChunkTrackingView.Positioned pos
            && pos.center().x == (player.getBlockX() >> 4)
            && pos.center().z == (player.getBlockZ() >> 4)
            && pos.viewDistance() == this.getPlayerViewDistance(player)) {
            return;
        }
        this.updateChunkTracking(player);
    }

    // Defer ChunkMap.move(ServerPlayer) from player-region workers to post-wave server-thread flush
    // on section crossings; intra-section micro-moves only mark the spatial grid for parallel tick.
    @Inject(method = "move(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), cancellable = true)
    private void prts$deferWorkerChunkMapMove(ServerPlayer player, CallbackInfo ci) {
        if (!io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.isWorkerActive()) {
            return;
        }
        if (KernelSettings.entityParallel() && this.entityMap.size() >= 256) {
            SectionPos last = player.getLastSectionPos();
            if (last != null
                && (player.getBlockX() >> 4) == last.x()
                && (player.getBlockY() >> 4) == last.y()
                && (player.getBlockZ() >> 4) == last.z()) {
                this.prts$trackerGrid.markPlayerMoved(player);
                ci.cancel();
                return;
            }
        }
        ChunkMap self = (ChunkMap) (Object) this;
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects.deferBroadcast(() -> {
            if (!player.isRemoved()) {
                self.move(player);
            }
        })) {
            ci.cancel();
        }
    }

    // Visit only local view-bounded 64-block cells on section crossings/teleports (syncing spatial
    // grid immediately for same-tick broadcasts/nearest-player/plugin packets), while deferring
    // intra-section small moves to parallel ChunkMap.tick().
    @Redirect(method = "move", at = @At(value = "INVOKE", remap = false,
        target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;values()Lit/unimi/dsi/fastutil/objects/ObjectCollection;"))
    private ObjectCollection<ChunkMap.TrackedEntity> prts$nearTrackedOnMove(
            Int2ObjectMap<ChunkMap.TrackedEntity> map, ServerPlayer player) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return map.values();
        }
        SectionPos last = player.getLastSectionPos();
        boolean sectionChanged = last == null
            || (player.getBlockX() >> 4) != last.x()
            || (player.getBlockY() >> 4) != last.y()
            || (player.getBlockZ() >> 4) != last.z();
        if (sectionChanged) {
            this.prts$trackerGrid.syncEntity(player, this.serverViewDistance);
            return this.prts$trackerGrid.collectNear(player, last,
                map.get(player.getId()), this.serverViewDistance);
        }
        if (KernelSettings.entityParallel() && this.entityMap.size() >= 256) {
            this.prts$trackerGrid.markPlayerMoved(player);
            return ObjectLists.emptyList();
        }
        if (this.prts$trackerGrid.shouldCoalesceMove(player, this.level.getGameTime(), last)) {
            return ObjectLists.emptyList();
        }
        return this.prts$trackerGrid.collectNear(player, last,
            map.get(player.getId()), this.serverViewDistance);
    }

    // Skip out-of-range unseen non-vehicle trackers in ChunkMap.move without CallbackInfo allocation.
    @Redirect(method = "move", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ChunkMap$TrackedEntity;updatePlayer(Lnet/minecraft/server/level/ServerPlayer;)V"))
    private void prts$skipFarUnseenOnMove(ChunkMap.TrackedEntity tracker, ServerPlayer player) {
        if (KernelSettings.entityOrChunkParallelFast()
            && (Object) tracker instanceof SpatialTrackerGrid.TrackedEntityBridge bridge) {
            Entity entity = bridge.prts$entity();
            if (entity == player) {
                return;
            }
            if (entity != null && !entity.isVehicle()) {
                double dx = player.getX() - entity.getX();
                double dz = player.getZ() - entity.getZ();
                double maxRange = Math.min(entity.getType().clientTrackingRange() * 16,
                    Math.max(2, this.serverViewDistance) * 16);
                if (dx * dx + dz * dz > maxRange * maxRange) {
                    java.util.Set<net.minecraft.server.network.ServerPlayerConnection> seen = bridge.prts$seenBy();
                    if (seen.isEmpty() || !seen.contains(player.connection)) {
                        return;
                    }
                }
            }
        }
        tracker.updatePlayer(player);
    }

    // Restrict self-tracker player updates on move to nearby/prior-cell/global players.
    @Redirect(method = "move", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;players()Ljava/util/List;"))
    private List<ServerPlayer> prts$nearPlayersOnMove(ServerLevel level, ServerPlayer player) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return level.players();
        }
        return this.prts$trackerGrid.collectNearPlayers(player, player.getLastSectionPos(),
            this.serverViewDistance);
    }

    // Sync cell membership lazily on section crossings and restrict updates to nearby players.
    @Redirect(method = "tick()V", at = @At(value = "INVOKE", ordinal = 0,
        target = "Lnet/minecraft/server/level/ChunkMap$TrackedEntity;updatePlayers(Ljava/util/List;)V"))
    private void prts$nearPlayersOnTickUpdate(ChunkMap.TrackedEntity tracker, List<ServerPlayer> allPlayers) {
        if (KernelSettings.entityOrChunkParallelFast()
            && (Object) tracker instanceof SpatialTrackerGrid.TrackedEntityBridge bridge) {
            Entity entity = bridge.prts$entity();
            if (entity != null) {
                this.prts$trackerGrid.syncEntity(entity, this.serverViewDistance);
                if (!entity.isVehicle()) {
                    int viewBlocks = Math.max(2, this.serverViewDistance) * 16;
                    tracker.updatePlayers(this.prts$trackerGrid.collectNearPlayersAt(
                        entity.getBlockX(), entity.getBlockZ(), viewBlocks));
                    return;
                }
            }
        }
        tracker.updatePlayers(allPlayers);
    }

    // Replace the O(entities * movedPlayers) second loop in ChunkMap.tick() with O(local) spatial lookups.
    @Redirect(method = "tick()V", at = @At(value = "INVOKE",
        target = "Ljava/util/List;isEmpty()Z"))
    private boolean prts$spatialUpdateMovedPlayers(List<ServerPlayer> movedPlayers) {
        if (movedPlayers.isEmpty()) {
            return true;
        }
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return false;
        }
        for (int i = 0, n = movedPlayers.size(); i < n; i++) {
            ServerPlayer player = movedPlayers.get(i);
            ObjectCollection<ChunkMap.TrackedEntity> near = this.prts$trackerGrid.collectNear(
                player, player.getLastSectionPos(), this.entityMap.get(player.getId()),
                this.serverViewDistance);
            for (ChunkMap.TrackedEntity te : near) {
                te.updatePlayer(player);
            }
        }
        return true;
    }

    /** @author PRTS @reason Zero-allocation spatial lookup for anyPlayerCloseEnoughForSpawning without CallbackInfoReturnable or lambda capture. */
    @org.spongepowered.asm.mixin.Overwrite
    boolean anyPlayerCloseEnoughForSpawning(ChunkPos chunkPos) {
        if (KernelSettings.entityOrChunkParallelFast()) {
            List<ServerPlayer> allPlayers = this.level.players();
            if (allPlayers.size() <= 32) {
                for (int i = 0, n = allPlayers.size(); i < n; i++) {
                    if (this.playerIsCloseEnoughForSpawning(allPlayers.get(i), chunkPos)) {
                        return true;
                    }
                }
                return false;
            }
            return this.prts$trackerGrid.anyNearPlayerCloseForSpawning(chunkPos);
        }
        if (!this.getDistanceManager().hasPlayersNearby(chunkPos.toLong())) {
            return false;
        }
        for (ServerPlayer player : this.playerMap.getAllPlayers()) {
            if (this.playerIsCloseEnoughForSpawning(player, chunkPos)) {
                return true;
            }
        }
        return false;
    }

    // Direct spatial lookup for getPlayersCloseForSpawning without AbstractSet or empty-list allocations.
    @Inject(method = "getPlayersCloseForSpawning(Lnet/minecraft/world/level/ChunkPos;)Ljava/util/List;",
        at = @At("HEAD"), cancellable = true)
    private void prts$fastPlayersCloseForSpawning(ChunkPos chunkPos,
                                                  CallbackInfoReturnable<List<ServerPlayer>> cir) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return;
        }
        List<ServerPlayer> allPlayers = this.level.players();
        if (allPlayers.size() <= 32) {
            List<ServerPlayer> result = null;
            for (int i = 0, n = allPlayers.size(); i < n; i++) {
                ServerPlayer player = allPlayers.get(i);
                if (this.playerIsCloseEnoughForSpawning(player, chunkPos)) {
                    if (result == null) {
                        result = new ArrayList<>(2);
                    }
                    result.add(player);
                }
            }
            cir.setReturnValue(result == null ? java.util.Collections.emptyList() : result);
            return;
        }
        @SuppressWarnings("unchecked")
        List<ServerPlayer>[] box = new List[1];
        this.prts$trackerGrid.forEachNearPlayerAt(
            chunkPos.getMiddleBlockX(), chunkPos.getMiddleBlockZ(), 128, player -> {
                if (this.playerIsCloseEnoughForSpawning(player, chunkPos)) {
                    List<ServerPlayer> list = box[0];
                    if (list == null) {
                        list = new ArrayList<>(2);
                        box[0] = list;
                    }
                    list.add(player);
                }
            });
        cir.setReturnValue(box[0] == null ? java.util.Collections.emptyList() : box[0]);
    }

    // O(local players) spatial lookup for ChunkMap.onChunkReadyToSend instead of scanning all
    // dimension players on every chunk load completion.
    @Inject(method = "onChunkReadyToSend(Lnet/minecraft/world/level/chunk/LevelChunk;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$fastOnChunkReadyToSend(net.minecraft.world.level.chunk.LevelChunk chunk, CallbackInfo ci) {
        if (!KernelSettings.entityOrChunkParallelFast()
            || this.playerMap.getAllPlayers().size() < 16) {
            return;
        }
        ChunkPos chunkPos = chunk.getPos();
        int radiusBlocks = (this.serverViewDistance + 4) << 4;
        this.prts$trackerGrid.forEachNearPlayerAt(
            chunkPos.getMiddleBlockX(), chunkPos.getMiddleBlockZ(), radiusBlocks, player -> {
                if (player.getChunkTrackingView().contains(chunkPos)) {
                    markChunkPendingToSend(player, chunk);
                }
            });
        ci.cancel();
    }
}
