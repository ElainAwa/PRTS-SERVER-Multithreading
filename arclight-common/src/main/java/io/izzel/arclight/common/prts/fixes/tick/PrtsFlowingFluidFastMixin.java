/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import it.unimi.dsi.fastutil.objects.Object2ByteLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

/** Short-circuits FlowingFluid.canPassThroughWall for trivial empty-collision air/fluid pairs and
 * static full-cube solid blocks without allocating BlockStatePairKey or probing OCCLUSION_CACHE,
 * falling back to the exact vanilla cache and VoxelShape check for partial or dynamic blocks. */
@Mixin(FlowingFluid.class)
public abstract class PrtsFlowingFluidFastMixin {

    @Shadow
    @Final
    private static ThreadLocal<Object2ByteLinkedOpenHashMap<Block.BlockStatePairKey>> OCCLUSION_CACHE;

    /**
     * @author PRTS
     * @reason Avoid BlockStatePairKey allocation and ThreadLocal LRU hash probes on trivial fluid
     *     and full-cube solid pairs while keeping exact vanilla mergedFaceOccludes semantics.
     */
    @Overwrite
    private boolean canPassThroughWall(Direction dir, BlockGetter level, BlockPos pos1,
                                       BlockState state1, BlockPos pos2, BlockState state2) {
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
        Object2ByteLinkedOpenHashMap<Block.BlockStatePairKey> cache;
        if (!state1.getBlock().hasDynamicShape() && !state2.getBlock().hasDynamicShape()) {
            cache = OCCLUSION_CACHE.get();
        } else {
            cache = null;
        }
        Block.BlockStatePairKey key;
        if (cache != null) {
            key = new Block.BlockStatePairKey(state1, state2, dir);
            byte cached = cache.getAndMoveToFirst(key);
            if (cached != 127) {
                return cached != 0;
            }
        } else {
            key = null;
        }
        VoxelShape shape1 = state1.getCollisionShape(level, pos1);
        VoxelShape shape2 = state2.getCollisionShape(level, pos2);
        boolean pass = !Shapes.mergedFaceOccludes(shape1, shape2, dir);
        if (cache != null) {
            if (cache.size() == 200) {
                cache.removeLastByte();
            }
            cache.putAndMoveToFirst(key, (byte) (pass ? 1 : 0));
        }
        return pass;
    }
}
