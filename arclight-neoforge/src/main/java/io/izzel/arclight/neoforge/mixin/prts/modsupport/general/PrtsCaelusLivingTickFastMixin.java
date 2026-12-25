/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Method;

/**
 * Fast-paths CaelusEvents.livingTick for non-player living entities wearing nothing in the chest
 * slot and carrying no transient elytra flight modifier, avoiding per-tick modifier removal and
 * platform canFly checks while preserving exact behavior when a modifier is present.
 */
@LoadIfMod(modid = "caelus", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.illusivesoulworks.caelus.common.CaelusEvents", remap = false)
public abstract class PrtsCaelusLivingTickFastMixin {

    @Unique
    private static volatile boolean prts$caelusResolved;

    @Unique
    private static volatile Holder<Attribute> prts$fallFlyingAttr;

    @Unique
    private static volatile ResourceLocation prts$elytraModId;

    @Unique
    @SuppressWarnings("unchecked")
    private static boolean prts$ensureResolved(ClassLoader loader) {
        if (prts$caelusResolved) {
            return prts$fallFlyingAttr != null && prts$elytraModId != null;
        }
        try {
            Class<?> apiCls = Class.forName("com.illusivesoulworks.caelus.api.CaelusApi", false, loader);
            Method getInstance = apiCls.getMethod("getInstance");
            Object api = getInstance.invoke(null);
            if (api != null) {
                Object attrObj = apiCls.getMethod("getFallFlyingAttribute").invoke(api);
                Object modObj = apiCls.getMethod("getElytraModifier").invoke(api);
                if (attrObj instanceof Holder<?> holder && modObj instanceof AttributeModifier mod) {
                    prts$fallFlyingAttr = (Holder<Attribute>) holder;
                    prts$elytraModId = mod.id();
                }
            }
        } catch (Throwable ignored) {
        } finally {
            prts$caelusResolved = true;
        }
        return prts$fallFlyingAttr != null && prts$elytraModId != null;
    }

    @Inject(
        method = "livingTick(Lnet/minecraft/world/entity/LivingEntity;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$skipEmptyChestNonPlayer(LivingEntity living, CallbackInfo ci) {
        if (living == null || living instanceof Player) {
            return;
        }
        if (!living.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) {
            return;
        }
        if (!prts$ensureResolved(living.getClass().getClassLoader())) {
            return;
        }
        AttributeInstance attr = living.getAttribute(prts$fallFlyingAttr);
        if (attr == null || !attr.hasModifier(prts$elytraModId)) {
            ci.cancel();
        }
    }
}
