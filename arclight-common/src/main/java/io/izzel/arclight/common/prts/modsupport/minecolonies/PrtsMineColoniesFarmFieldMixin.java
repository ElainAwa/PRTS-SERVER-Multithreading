/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.minecolonies;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsMineColoniesFarmSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Rejects the upper half of a scarecrow in {@code FarmField.isValidPlacement} so existing ghost
 * extensions created at {@code y + 1} are removed automatically during colony cleanup.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.buildingextensions.FarmField", remap = false)
public abstract class PrtsMineColoniesFarmFieldMixin {

    @Invoker("getPosition")
    protected abstract BlockPos prts$getPosition();

    @Inject(method = "isValidPlacement", at = @At("RETURN"), cancellable = true, remap = false)
    private void prts$rejectUpperScarecrowHalf(@Coerce Object colony, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || colony == null) {
            return;
        }
        Level world = PrtsMineColoniesFarmSupport.colonyWorld(colony);
        BlockPos pos = prts$getPosition();
        if (world != null && pos != null && PrtsMineColoniesFarmSupport.isUpperScarecrowHalf(world.getBlockState(pos))) {
            cir.setReturnValue(false);
        }
    }
}
