/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.minecolonies;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsMineColoniesFarmSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Normalizes server-side right clicks on the upper half of a MineColonies scarecrow to the lower
 * half so {@code addBuildingExtensionIfMissing} cannot register a ghost seedless farm field at
 * {@code y + 1}.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.blocks.BlockScarecrow", remap = false)
public abstract class PrtsMineColoniesScarecrowMixin {

    @Invoker("useItemOn")
    protected abstract ItemInteractionResult prts$invokeUseItemOn(
        ItemStack stack, BlockState state, Level level, BlockPos pos,
        Player player, InteractionHand hand, BlockHitResult hitResult);

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$normalizeUpperHalfToLower(
        ItemStack stack, BlockState state, Level level, BlockPos pos,
        Player player, InteractionHand hand, BlockHitResult hitResult,
        CallbackInfoReturnable<ItemInteractionResult> cir) {
        if (level.isClientSide || !PrtsMineColoniesFarmSupport.isUpperScarecrowHalf(state)) {
            return;
        }
        BlockPos lowerPos = pos.below();
        BlockState lowerState = level.getBlockState(lowerPos);
        if (lowerState.getBlock() == (Object) this && PrtsMineColoniesFarmSupport.isLowerScarecrowHalf(lowerState)) {
            cir.setReturnValue(prts$invokeUseItemOn(stack, lowerState, level, lowerPos, player, hand, hitResult));
        } else {
            cir.setReturnValue(ItemInteractionResult.FAIL);
        }
    }
}
