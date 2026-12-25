/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import io.izzel.arclight.neoforge.mixin.prts.modsupport.general.PrtsEntityPersistentDataAccessor;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fast-paths Create DivingBootsItem.accelerateDescentUnderwater for entities wearing no boots and
 * carrying no HeavyBoots marker, avoiding redundant per-tick CompoundTag allocations. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.equipment.armor.DivingBootsItem", remap = false)
public abstract class PrtsCreateDivingBootsFastMixin {

    @Inject(
        method = "accelerateDescentUnderwater(Lnet/neoforged/neoforge/event/tick/EntityTickEvent$Pre;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$skipUnbootedLiving(EntityTickEvent.Pre event, CallbackInfo ci) {
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity living)) {
            ci.cancel();
            return;
        }
        if (living.getItemBySlot(EquipmentSlot.FEET).isEmpty()) {
            CompoundTag raw = ((PrtsEntityPersistentDataAccessor) living).prts$getRawPersistentData();
            if (raw == null || !raw.contains("HeavyBoots")) {
                ci.cancel();
            }
        }
    }
}
