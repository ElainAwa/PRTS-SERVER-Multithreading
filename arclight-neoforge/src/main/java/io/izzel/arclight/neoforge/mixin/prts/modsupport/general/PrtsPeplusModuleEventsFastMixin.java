/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fast-paths PEPlus ModuleEvents.onEntityTick for unarmored living entities carrying no active
 * potion effects, avoiding per-tick EquipmentSlot array and ArrayList allocations. */
@LoadIfMod(modid = "peplus", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.zanghero.peplus.gameplay.ModuleEvents", remap = false)
public abstract class PrtsPeplusModuleEventsFastMixin {

    @Inject(
        method = "onEntityTick(Lnet/neoforged/neoforge/event/tick/EntityTickEvent$Post;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private void prts$skipUnarmoredNoEffectLiving(EntityTickEvent.Post event, CallbackInfo ci) {
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity living) || living.level().isClientSide()) {
            ci.cancel();
            return;
        }
        if (living.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                && living.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                && living.getItemBySlot(EquipmentSlot.LEGS).isEmpty()
                && living.getItemBySlot(EquipmentSlot.FEET).isEmpty()
                && living.getActiveEffects().isEmpty()) {
            ci.cancel();
        }
    }
}
