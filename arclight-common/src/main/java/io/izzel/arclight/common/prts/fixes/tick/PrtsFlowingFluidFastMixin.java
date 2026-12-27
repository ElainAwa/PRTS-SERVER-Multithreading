/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Mixin;

/** Short-circuits FlowingFluid.canPassThroughWall for trivial empty-collision air/fluid pairs and
 * static full-cube solid blocks without allocating BlockStatePairKey or probing OCCLUSION_CACHE,
 * delegating all partial or dynamic blocks through the original vanilla path. */
@Mixin(FlowingFluid.class)
public abstract class PrtsFlowingFluidFastMixin {

    @WrapMethod(method = "canPassThroughWall(Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z")
    private boolean prts$fastCanPassThroughWall(Direction dir, BlockGetter level, BlockPos pos1,
                                                BlockState state1, BlockPos pos2, BlockState state2,
                                                Operation<Boolean> original) {
        if (KernelSettings.entityParallelFast()) {
            Block b1 = state1.getBlock();
            Block b2 = state2.getBlock();
            if ((state1.isAir() || b1 == Blocks.WATER || b1 == Blocks.LAVA)
                && (state2.isAir() || b2 == Blocks.WATER || b2 == Blocks.LAVA)) {
                return true;
            }
            if ((state1.canOcclude() && !b1.hasDynamicShape() && state1.isCollisionShapeFullBlock(level, pos1))
                || (state2.canOcclude() && !b2.hasDynamicShape() && state2.isCollisionShapeFullBlock(level, pos2))) {
                return false;
            }
        }
        return original.call(dir, level, pos1, state1, pos2, state2);
    }
}
