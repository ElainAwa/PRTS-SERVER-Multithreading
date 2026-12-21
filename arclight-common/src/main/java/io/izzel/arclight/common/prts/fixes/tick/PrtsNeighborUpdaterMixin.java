/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.CollectingNeighborUpdater;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.util.IdentityHashMap;

/** Isolates non-main-thread neighbor updates onto thread-private CollectingNeighborUpdater
 * instances so concurrent entity/BE/tick/mod waves never race on the level's shared counter. */
@Mixin(CollectingNeighborUpdater.class)
public abstract class PrtsNeighborUpdaterMixin
    implements TickParallelRuntime.WorkerNeighborUpdaterBridge, ModWaveScope.WorkerNeighborUpdaterBridge {

    @Unique
    private static final ThreadLocal<IdentityHashMap<Level, CollectingNeighborUpdater>> PRTS$OFF_THREAD_UPDATERS =
        ThreadLocal.withInitial(() -> new IdentityHashMap<>(2));

    @Shadow
    @Final
    private Level level;

    @Shadow
    @Final
    private int maxChainedNeighborUpdates;

    @Unique
    private boolean prts$workerLocal;

    @Override
    public void prts$markWorkerLocal() {
        this.prts$workerLocal = true;
    }

    @Unique
    @SuppressWarnings("unchecked")
    @Nullable
    private CollectingNeighborUpdater prts$resolveWorkerUpdater() {
        CollectingNeighborUpdater local = TickParallelRuntime.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        if (local == null) {
            local = ModWaveScope.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        }
        if (local != null) {
            return local;
        }
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            if (wt.lastNeighborUpdaterLevel == this.level
                    && wt.lastNeighborUpdater instanceof CollectingNeighborUpdater cached) {
                return cached;
            }
            if (wt.lastNeighborUpdaterLevel == null) {
                CollectingNeighborUpdater updater = prts$newWorkerLocalUpdater();
                wt.lastNeighborUpdaterLevel = this.level;
                wt.lastNeighborUpdater = updater;
                return updater;
            }
            IdentityHashMap<Level, CollectingNeighborUpdater> map =
                (IdentityHashMap<Level, CollectingNeighborUpdater>) wt.neighborUpdaters;
            if (map == null) {
                map = new IdentityHashMap<>(2);
                if (wt.lastNeighborUpdater instanceof CollectingNeighborUpdater prev) {
                    map.put((Level) wt.lastNeighborUpdaterLevel, prev);
                }
                wt.neighborUpdaters = map;
            }
            CollectingNeighborUpdater updater = map.get(this.level);
            if (updater == null) {
                updater = prts$newWorkerLocalUpdater();
                map.put(this.level, updater);
            }
            wt.lastNeighborUpdaterLevel = this.level;
            wt.lastNeighborUpdater = updater;
            return updater;
        }
        return null;
    }

    @Unique
    private boolean prts$isOffMainServerThread() {
        return this.level instanceof ServerLevel serverLevel
            && serverLevel.getServer() != null
            && Thread.currentThread() != serverLevel.getServer().getRunningThread();
    }

    @Unique
    private CollectingNeighborUpdater prts$acquireOffThreadUpdater(boolean[] created) {
        IdentityHashMap<Level, CollectingNeighborUpdater> map = PRTS$OFF_THREAD_UPDATERS.get();
        CollectingNeighborUpdater updater = map.get(this.level);
        if (updater == null) {
            updater = prts$newWorkerLocalUpdater();
            map.put(this.level, updater);
            created[0] = true;
        }
        return updater;
    }

    @Unique
    private void prts$releaseOffThreadUpdater() {
        IdentityHashMap<Level, CollectingNeighborUpdater> map = PRTS$OFF_THREAD_UPDATERS.get();
        map.remove(this.level);
        if (map.isEmpty()) {
            PRTS$OFF_THREAD_UPDATERS.remove();
        }
    }

    @Unique
    private CollectingNeighborUpdater prts$newWorkerLocalUpdater() {
        CollectingNeighborUpdater updater = new CollectingNeighborUpdater(this.level, this.maxChainedNeighborUpdates);
        if (updater instanceof TickParallelRuntime.WorkerNeighborUpdaterBridge bridge) {
            bridge.prts$markWorkerLocal();
        }
        return updater;
    }

    @Inject(method = "shapeUpdate(Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;II)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$routeShapeUpdate(Direction dir, BlockState state, BlockPos pos,
                                       BlockPos neighborPos, int flags, int recursionLeft,
                                       CallbackInfo ci) {
        if (this.prts$workerLocal) {
            return;
        }
        CollectingNeighborUpdater local = prts$resolveWorkerUpdater();
        if (local != null) {
            local.shapeUpdate(dir, state, pos, neighborPos, flags, recursionLeft);
            ci.cancel();
            return;
        }
        if (prts$isOffMainServerThread()) {
            boolean[] created = new boolean[1];
            CollectingNeighborUpdater offThread = prts$acquireOffThreadUpdater(created);
            try {
                offThread.shapeUpdate(dir, state, pos, neighborPos, flags, recursionLeft);
            } finally {
                if (created[0]) {
                    prts$releaseOffThreadUpdater();
                }
            }
            ci.cancel();
        }
    }

    @Inject(method = "neighborChanged(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$routeNeighborChangedPos(BlockPos pos, Block block, BlockPos fromPos,
                                              CallbackInfo ci) {
        if (this.prts$workerLocal) {
            return;
        }
        CollectingNeighborUpdater local = prts$resolveWorkerUpdater();
        if (local != null) {
            local.neighborChanged(pos, block, fromPos);
            ci.cancel();
            return;
        }
        if (prts$isOffMainServerThread()) {
            boolean[] created = new boolean[1];
            CollectingNeighborUpdater offThread = prts$acquireOffThreadUpdater(created);
            try {
                offThread.neighborChanged(pos, block, fromPos);
            } finally {
                if (created[0]) {
                    prts$releaseOffThreadUpdater();
                }
            }
            ci.cancel();
        }
    }

    @Inject(method = "neighborChanged(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;Z)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$routeNeighborChangedState(BlockState state, BlockPos pos, Block block,
                                                BlockPos fromPos, boolean movedByPiston,
                                                CallbackInfo ci) {
        if (this.prts$workerLocal) {
            return;
        }
        CollectingNeighborUpdater local = prts$resolveWorkerUpdater();
        if (local != null) {
            local.neighborChanged(state, pos, block, fromPos, movedByPiston);
            ci.cancel();
            return;
        }
        if (prts$isOffMainServerThread()) {
            boolean[] created = new boolean[1];
            CollectingNeighborUpdater offThread = prts$acquireOffThreadUpdater(created);
            try {
                offThread.neighborChanged(state, pos, block, fromPos, movedByPiston);
            } finally {
                if (created[0]) {
                    prts$releaseOffThreadUpdater();
                }
            }
            ci.cancel();
        }
    }

    @Inject(method = "updateNeighborsAtExceptFromFacing(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/Direction;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$routeUpdateNeighborsExcept(BlockPos pos, Block block,
                                                 @Nullable Direction skipSide, CallbackInfo ci) {
        if (this.prts$workerLocal) {
            return;
        }
        CollectingNeighborUpdater local = prts$resolveWorkerUpdater();
        if (local != null) {
            local.updateNeighborsAtExceptFromFacing(pos, block, skipSide);
            ci.cancel();
            return;
        }
        if (prts$isOffMainServerThread()) {
            boolean[] created = new boolean[1];
            CollectingNeighborUpdater offThread = prts$acquireOffThreadUpdater(created);
            try {
                offThread.updateNeighborsAtExceptFromFacing(pos, block, skipSide);
            } finally {
                if (created[0]) {
                    prts$releaseOffThreadUpdater();
                }
            }
            ci.cancel();
        }
    }
}
