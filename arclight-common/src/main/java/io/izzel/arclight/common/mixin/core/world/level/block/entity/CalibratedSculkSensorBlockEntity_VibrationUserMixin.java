/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.level.block.entity;

import io.izzel.arclight.common.prts.papersupport.PaperBlockHelpers;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.level.block.entity.CalibratedSculkSensorBlockEntity$VibrationUser")
public abstract class CalibratedSculkSensorBlockEntity_VibrationUserMixin {

    @Inject(method = "getListenerRadius", at = @At("HEAD"), cancellable = true)
    private void arclight$rangeOverride(CallbackInfoReturnable<Integer> cir) {
        Integer override = PaperBlockHelpers.SculkSensors.rangeOverride((VibrationSystem.User) (Object) this);
        if (override != null) {
            cir.setReturnValue(override);
        }
    }
}
