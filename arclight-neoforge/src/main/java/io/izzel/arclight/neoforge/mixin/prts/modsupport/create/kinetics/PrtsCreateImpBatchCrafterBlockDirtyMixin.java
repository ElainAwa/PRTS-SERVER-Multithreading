/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Flags BatchMechanicalCrafterBlockEntity redstone state dirty on neighbor block changes. */
@LoadIfMod(modid = "createimp", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.molox.createimp.block.batch_mechanical_crafter.BatchMechanicalCrafterBlock", remap = false)
public abstract class PrtsCreateImpBatchCrafterBlockDirtyMixin {

    @Inject(
        method = "neighborChanged(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;Z)V",
        at = @At("HEAD"),
        remap = false)
    private void prts$markBatchCrafterRedstoneDirty(BlockState state, Level level, BlockPos pos,
                                                    Block block, BlockPos fromPos, boolean isMoving,
                                                    CallbackInfo ci) {
        if (level != null && !level.isClientSide
                && level.getBlockEntity(pos) instanceof PrtsModConcurrency.RedstoneDirtyBridge bridge) {
            bridge.prts$markRedstoneDirty();
        }
    }
}
