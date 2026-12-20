/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers RedStoneWireBlock network callbacks from parallel worker waves to post-wave host flush
 * when third-party redstone engines (e.g. Alternate Current's per-level WireHandler) are present.
 * Priority 500 injects ahead of mod handlers at HEAD; zero overhead when absent or on host thread. */
@Mixin(value = RedStoneWireBlock.class, priority = 500)
public abstract class PrtsRedstoneWireParallelGuardMixin {

    @Unique
    private static final boolean PRTS$EXTERNAL_REDSTONE_ENGINE = prts$detectExternalRedstoneEngine();

    @Shadow
    protected abstract void neighborChanged(BlockState state, Level level, BlockPos pos,
                                            Block neighborBlock, BlockPos neighborPos, boolean movedByPiston);

    @Shadow
    protected abstract void onPlace(BlockState state, Level level, BlockPos pos,
                                    BlockState oldState, boolean movedByPiston);

    @Shadow
    protected abstract void onRemove(BlockState state, Level level, BlockPos pos,
                                     BlockState newState, boolean movedByPiston);

    @Unique
    private static boolean prts$detectExternalRedstoneEngine() {
        ClassLoader cl = RedStoneWireBlock.class.getClassLoader();
        try {
            Class.forName("alternate.current.wire.WireHandler", false, cl);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Unique
    private static boolean prts$deferIfWorker(Level level, Runnable action) {
        if (!PRTS$EXTERNAL_REDSTONE_ENGINE || level == null || level.isClientSide
                || !(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread)) {
            return false;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            modScope.deferPostAction(action);
            return true;
        }
        TickParallelRuntime.Scope tickScope = TickParallelRuntime.current();
        if (tickScope != null) {
            tickScope.deferPostAction(action);
            return true;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            beScope.deferPostAction(action);
            return true;
        }
        return OwnerWorkerSideEffects.deferBroadcast(action);
    }

    @Inject(method = "neighborChanged", at = @At("HEAD"), cancellable = true)
    private void prts$deferWireNeighborChanged(BlockState state, Level level, BlockPos pos,
                                               Block neighborBlock, BlockPos neighborPos,
                                               boolean movedByPiston, CallbackInfo ci) {
        if (!PRTS$EXTERNAL_REDSTONE_ENGINE || !(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread)) {
            return;
        }
        BlockPos p = pos.immutable();
        BlockPos np = neighborPos.immutable();
        if (prts$deferIfWorker(level, () -> {
            BlockState live = level.getBlockState(p);
            if (live.getBlock() == (Object) this) {
                this.neighborChanged(live, level, p, neighborBlock, np, movedByPiston);
            }
        })) {
            ci.cancel();
        }
    }

    @Inject(method = "onPlace", at = @At("HEAD"), cancellable = true)
    private void prts$deferWireOnPlace(BlockState state, Level level, BlockPos pos,
                                       BlockState oldState, boolean movedByPiston, CallbackInfo ci) {
        if (!PRTS$EXTERNAL_REDSTONE_ENGINE || !(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread)) {
            return;
        }
        BlockPos p = pos.immutable();
        if (prts$deferIfWorker(level, () -> {
            BlockState live = level.getBlockState(p);
            if (live.getBlock() == (Object) this) {
                this.onPlace(live, level, p, oldState, movedByPiston);
            }
        })) {
            ci.cancel();
        }
    }

    @Inject(method = "onRemove", at = @At("HEAD"), cancellable = true)
    private void prts$deferWireOnRemove(BlockState state, Level level, BlockPos pos,
                                        BlockState newState, boolean movedByPiston, CallbackInfo ci) {
        if (!PRTS$EXTERNAL_REDSTONE_ENGINE || !(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread)) {
            return;
        }
        BlockPos p = pos.immutable();
        if (prts$deferIfWorker(level, () -> this.onRemove(state, level, p, newState, movedByPiston))) {
            ci.cancel();
        }
    }
}
