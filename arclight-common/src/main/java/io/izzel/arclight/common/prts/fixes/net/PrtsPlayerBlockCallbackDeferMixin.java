/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Defers non-trivial Block.entityInside and Block.stepOn callbacks during player-region worker
 * execution to deterministic post-wave server-thread flush while allowing no-op vanilla/modded
 * terrain blocks to complete inline with zero contention, and makes Entity.getInBlockState safe
 * against concurrent setPosRaw cache invalidations across parallel entity regions. */
@Mixin(Entity.class)
public abstract class PrtsPlayerBlockCallbackDeferMixin {

    @Shadow private BlockState inBlockState;
    @Shadow public abstract Level level();
    @Shadow public abstract BlockPos blockPosition();

    @Inject(method = "getInBlockState", at = @At("HEAD"), cancellable = true)
    private void prts$threadSafeGetInBlockState(CallbackInfoReturnable<BlockState> cir) {
        BlockState state = this.inBlockState;
        if (io.izzel.arclight.common.prts.support.PrtsSableBridge.isAvailable()
            && (io.izzel.arclight.common.prts.support.PrtsSableBridge.isTrackingSubLevel((Entity) (Object) this)
                || (state == null && io.izzel.arclight.common.prts.support.PrtsSableBridge.hasSubLevels(this.level())))) {
            return;
        }
        if (state == null) {
            state = this.level().getBlockState(this.blockPosition());
            this.inBlockState = state;
        }
        cir.setReturnValue(state);
    }

    @WrapOperation(method = "checkInsideBlocks", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/state/BlockState;entityInside(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)V"))
    private void prts$deferSideEffectEntityInside(BlockState state, Level level, BlockPos pos, Entity entity,
                                                  Operation<Void> original) {
        if (PlayerRegionParallelRuntime.isWorkerActive()) {
            if (PlayerRegionParallelRuntime.isPureEntityInsideBlock(state.getBlock())) {
                return;
            }
            BlockPos immutable = pos.immutable();
            if (OwnerWorkerSideEffects.deferBroadcast(() -> {
                if (!entity.isRemoved() && entity.isAlive()) {
                    original.call(state, level, immutable, entity);
                }
            })) {
                return;
            }
        }
        original.call(state, level, pos, entity);
    }

    @WrapOperation(method = "move", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/Block;stepOn(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/Entity;)V"))
    private void prts$deferSideEffectStepOn(Block block, Level level, BlockPos pos, BlockState state, Entity entity,
                                            Operation<Void> original) {
        if (PlayerRegionParallelRuntime.isWorkerActive()) {
            if (PlayerRegionParallelRuntime.isPureStepOnBlock(block)) {
                return;
            }
            BlockPos immutable = pos.immutable();
            if (OwnerWorkerSideEffects.deferBroadcast(() -> {
                if (!entity.isRemoved() && entity.isAlive()) {
                    original.call(block, level, immutable, state, entity);
                }
            })) {
                return;
            }
        }
        original.call(block, level, pos, state, entity);
    }
}
