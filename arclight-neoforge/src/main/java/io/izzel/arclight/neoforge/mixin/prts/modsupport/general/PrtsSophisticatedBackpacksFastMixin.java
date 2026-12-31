/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.neoforge.prts.kernel.PrtsBackpackTagCacheBridge;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fast-paths SophisticatedBackpacks EntityBackpackAdditionHandler.onLivingUpdate when an entity
 * carries no sophisticatedbackpacks persistent data tag, avoiding empty CompoundTag allocations
 * and repeated hash lookups. */
@LoadIfMod(modid = "sophisticatedbackpacks", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.common.EntityBackpackAdditionHandler", remap = false)
public abstract class PrtsSophisticatedBackpacksFastMixin {

    @Inject(
        method = "onLivingUpdate(Lnet/neoforged/neoforge/event/tick/EntityTickEvent$Post;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$skipWithoutBackpackTag(EntityTickEvent.Post event, CallbackInfo ci) {
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity living) || living instanceof Player || living.level().isClientSide) {
            ci.cancel();
            return;
        }
        CompoundTag raw = ((PrtsEntityPersistentDataAccessor) living).prts$getRawPersistentData();
        if (raw == null) {
            ci.cancel();
            return;
        }
        if (living instanceof PrtsBackpackTagCacheBridge cache) {
            if (!cache.prts$hasSophisticatedBackpackTag(raw)) {
                ci.cancel();
            }
            return;
        }
        if (!raw.contains("sophisticatedbackpacks")) {
            ci.cancel();
        }
    }
}
