/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces Create's shared static {@code ExtendoGripItem.lastActiveDamageSource} handoff between
 * {@code bufferLivingAttackEvent} and {@code attacksByExtendoGripHaveMoreKnockback} with a
 * thread-local slot so concurrent entity damage ticks on worker threads never race and throw NPE.
 *
 * <p>Uses {@code @Inject(HEAD, cancellable = true)} on both static handlers to preserve exact
 * vanilla single-thread semantics while eliminating cross-thread static field mutation.
 */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.equipment.extendoGrip.ExtendoGripItem", remap = false)
public abstract class PrtsCreateExtendoGripConcurrentMixin {

    @Unique
    private static final ThreadLocal<DamageSource> prts$threadLocalDamageSource = new ThreadLocal<>();

    @Shadow(remap = false)
    private static void findAndDamageExtendoGrip(Player player) {
    }

    @Shadow(remap = false)
    private static boolean isHoldingExtendoGrip(Player player) {
        return false;
    }

    @Inject(
        method = "bufferLivingAttackEvent(Lnet/neoforged/neoforge/event/entity/living/LivingIncomingDamageEvent;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$bufferThreadLocalAttackEvent(LivingIncomingDamageEvent event, CallbackInfo ci) {
        DamageSource source = event.getSource();
        if (source == null) {
            prts$threadLocalDamageSource.remove();
            ci.cancel();
            return;
        }
        prts$threadLocalDamageSource.set(source);
        Entity attacker = source.getEntity();
        if (attacker instanceof Player player) {
            findAndDamageExtendoGrip(player);
        }
        ci.cancel();
    }

    @Inject(
        method = "attacksByExtendoGripHaveMoreKnockback(Lnet/neoforged/neoforge/event/entity/living/LivingKnockBackEvent;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$knockbackFromThreadLocalSource(LivingKnockBackEvent event, CallbackInfo ci) {
        DamageSource source = prts$threadLocalDamageSource.get();
        if (source == null) {
            ci.cancel();
            return;
        }
        prts$threadLocalDamageSource.remove();
        Entity direct = source.getDirectEntity();
        if (direct instanceof Player player && isHoldingExtendoGrip(player)) {
            event.setStrength(event.getStrength() + 2.0f);
        }
        ci.cancel();
    }
}
