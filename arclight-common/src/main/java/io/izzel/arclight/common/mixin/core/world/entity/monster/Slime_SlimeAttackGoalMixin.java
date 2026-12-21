/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.monster;

import io.izzel.arclight.common.bridge.core.world.entity.monster.SlimeBridge;
import net.minecraft.world.entity.monster.Slime;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.world.entity.monster.Slime$SlimeAttackGoal")
public abstract class Slime_SlimeAttackGoalMixin {

    @Shadow
    @Final
    private Slime slime;

    @Inject(method = "canUse", at = @At("HEAD"), cancellable = true)
    private void arclight$requireWander(CallbackInfoReturnable<Boolean> cir) {
        if (!((SlimeBridge) this.slime).bridge$canWander()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canContinueToUse", at = @At("HEAD"), cancellable = true)
    private void arclight$continueWander(CallbackInfoReturnable<Boolean> cir) {
        if (!((SlimeBridge) this.slime).bridge$canWander()) {
            cir.setReturnValue(false);
        }
    }
}
