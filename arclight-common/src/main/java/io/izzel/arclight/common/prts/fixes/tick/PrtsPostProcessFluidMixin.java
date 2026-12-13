/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Defers newly generated chunk fluid post-processing ticks from the synchronous main-thread
 * chunk promotion path into LevelTicks and skips no-op Level.setBlock calls when neighbour shape
 * updates leave the block state unchanged. */
@Mixin(LevelChunk.class)
public abstract class PrtsPostProcessFluidMixin {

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
