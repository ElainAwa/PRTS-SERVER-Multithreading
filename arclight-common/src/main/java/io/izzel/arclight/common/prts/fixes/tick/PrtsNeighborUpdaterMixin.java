/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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

/** Routes neighbor update chains initiated inside a parallel tick island to an island-local
 * CollectingNeighborUpdater so disjoint islands never contend on the level's shared deque. */
@Mixin(CollectingNeighborUpdater.class)
public abstract class PrtsNeighborUpdaterMixin
    implements TickParallelRuntime.WorkerNeighborUpdaterBridge, ModWaveScope.WorkerNeighborUpdaterBridge {

    @Shadow
    @Final
    private int maxChainedNeighborUpdates;

    @Unique
    private boolean prts$workerLocal;

    @Override
    public void prts$markWorkerLocal() {
        this.prts$workerLocal = true;
    }

    @Inject(method = "shapeUpdate(Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;II)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$routeShapeUpdate(Direction dir, BlockState state, BlockPos pos,
                                       BlockPos neighborPos, int flags, int recursionLeft,
                                       CallbackInfo ci) {
        if (this.prts$workerLocal) {
            return;
        }
        CollectingNeighborUpdater local = TickParallelRuntime.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        if (local == null) {
            local = ModWaveScope.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        }
        if (local != null) {
            local.shapeUpdate(dir, state, pos, neighborPos, flags, recursionLeft);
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
        CollectingNeighborUpdater local = TickParallelRuntime.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        if (local == null) {
            local = ModWaveScope.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        }
        if (local != null) {
            local.neighborChanged(pos, block, fromPos);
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
        CollectingNeighborUpdater local = TickParallelRuntime.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        if (local == null) {
            local = ModWaveScope.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        }
        if (local != null) {
            local.neighborChanged(state, pos, block, fromPos, movedByPiston);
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
        CollectingNeighborUpdater local = TickParallelRuntime.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        if (local == null) {
            local = ModWaveScope.workerNeighborUpdater(this.maxChainedNeighborUpdates);
        }
        if (local != null) {
            local.updateNeighborsAtExceptFromFacing(pos, block, skipSide);
            ci.cancel();
        }
    }
}
