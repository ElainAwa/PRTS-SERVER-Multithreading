/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Serializes cross-component damage and potion-effect mutations through the parked host thread
 * when an owner or mod-wave worker strikes a target outside its conflict-ordered component. */
@Mixin(LivingEntity.class)
public abstract class PrtsOwnerLivingCombatMixin {

    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateCrossComponentHurt(DamageSource source, float amount,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (!OwnerHostEventDispatch.active()) {
            return;
        }
        boolean entityWorker = OwnerWorkerSideEffects.active();
        if (!entityWorker && !ModWaveScope.active() && !OwnerUnitPermit.hasHostPumpedWorkerLease()) {
            return;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        if (entityWorker && OwnerWorkerSideEffects.inSameComponent(self)) {
            return;
        }
        boolean result = Boolean.TRUE.equals(entityWorker
            ? OwnerWorkerSideEffects.runOnHost(() -> self.hurt(source, amount))
            : OwnerHostEventDispatch.callOnHost(() -> self.hurt(source, amount)));
        cir.setReturnValue(result);
    }

    @Inject(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateCrossComponentAddEffect(MobEffectInstance effect, Entity source,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (!OwnerHostEventDispatch.active()) {
            return;
        }
        boolean entityWorker = OwnerWorkerSideEffects.active();
        ModWaveScope modScope = ModWaveScope.current();
        if (!entityWorker && modScope == null && !OwnerUnitPermit.hasHostPumpedWorkerLease()) {
            return;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        if (!(self instanceof Player)
                && EntityPotionEffectEvent.getHandlerList().getRegisteredListeners().length == 0) {
            if ((entityWorker && OwnerWorkerSideEffects.inSameComponent(self))
                    || (modScope != null && modScope.ownsEntityWrite(self))) {
                return;
            }
        }
        boolean result = Boolean.TRUE.equals(entityWorker
            ? OwnerWorkerSideEffects.runOnHost(() -> self.addEffect(effect, source))
            : OwnerHostEventDispatch.callOnHost(() -> self.addEffect(effect, source)));
        cir.setReturnValue(result);
    }
}
