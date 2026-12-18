/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Serializes cross-component damage and potion-effect mutations through the parked host thread
 * when an owner worker strikes a target outside its conflict-ordered component (such as first-tick
 * aggro or a ServerPlayer). Once combat links exist, both entities share a K1 conflict component
 * on subsequent ticks and run directly in component order without host hand-off. */
@Mixin(LivingEntity.class)
public abstract class PrtsOwnerLivingCombatMixin {

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateCrossComponentHurt(DamageSource source, float amount,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (!OwnerWorkerSideEffects.active() || !OwnerHostEventDispatch.active()) {
            return;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        if (OwnerWorkerSideEffects.inSameComponent(self)) {
            return;
        }
        boolean result = Boolean.TRUE.equals(
            OwnerWorkerSideEffects.runOnHost(() -> self.hurt(source, amount)));
        cir.setReturnValue(result);
    }

    @Inject(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateCrossComponentAddEffect(MobEffectInstance effect, Entity source,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (!OwnerWorkerSideEffects.active() || !OwnerHostEventDispatch.active()) {
            return;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        if (OwnerWorkerSideEffects.inSameComponent(self)) {
            return;
        }
        boolean result = Boolean.TRUE.equals(
            OwnerWorkerSideEffects.runOnHost(() -> self.addEffect(effect, source)));
        cir.setReturnValue(result);
    }
}
