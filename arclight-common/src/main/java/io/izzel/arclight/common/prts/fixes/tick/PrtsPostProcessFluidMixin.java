/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers chunk generation post-processing past active parallel waves (preventing host/worker
 * lock inversions through Level.setBlock hooks), routes post-process fluid ticks into LevelTicks,
 * and skips no-op Level.setBlock calls when neighbour shape updates leave the state unchanged. */
@Mixin(LevelChunk.class)
public abstract class PrtsPostProcessFluidMixin {

    @Inject(method = "postProcessGeneration()V", at = @At("HEAD"), cancellable = true)
    private void prts$deferPostProcessIfInWave(CallbackInfo ci) {
        LevelChunk self = (LevelChunk) (Object) this;
        if (self.getLevel() instanceof ServerLevel
            && OwnerReadDemand.deferChunkLifecycleIfInWave(self::postProcessGeneration)) {
            ci.cancel();
        }
    }

    @Redirect(method = "postProcessGeneration()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/material/FluidState;tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"))
    private void prts$schedulePostProcessFluid(FluidState fluidState, Level level, BlockPos pos) {
        if (KernelSettings.entityOrChunkParallelFast() && level instanceof ServerLevel) {
            level.scheduleTick(pos, fluidState.getType(), 0);
            return;
        }
        fluidState.tick(level, pos);
    }

    @Redirect(method = "postProcessGeneration()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean prts$skipNoOpPostProcessSetBlock(Level level, BlockPos pos, BlockState updated, int flags) {
        if (KernelSettings.entityOrChunkParallelFast()
            && ((LevelChunk) (Object) this).getBlockState(pos) == updated) {
            return false;
        }
        return level.setBlock(pos, updated, flags);
    }
}
