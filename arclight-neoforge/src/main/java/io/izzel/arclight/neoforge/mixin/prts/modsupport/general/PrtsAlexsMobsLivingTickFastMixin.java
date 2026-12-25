/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pufferfish;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Fast-paths Alex's Mobs ServerEvents.onLivingTick for unarmored non-player, non-pufferfish
 * living entities with empty Citadel data, avoiding repeated armor registry and NBT checks. */
@LoadIfMod(modid = "alexsmobs", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.github.alexthe666.alexsmobs.event.ServerEvents", remap = false)
public abstract class PrtsAlexsMobsLivingTickFastMixin {

    @Unique
    private static volatile EntityDataAccessor<CompoundTag> prts$citadelAccessor;

    @Unique
    private static volatile Class<?> prts$citadelIface;

    @Unique
    private static volatile MethodHandle prts$getCitadelDataMh;

    @Unique
    private static volatile boolean prts$citadelResolved;

    @Unique
    @SuppressWarnings("unchecked")
    private static void prts$ensureCitadelResolved(ClassLoader loader) {
        if (prts$citadelResolved) {
            return;
        }
        try {
            Field[] fields = LivingEntity.class.getDeclaredFields();
            for (int i = 0; i < fields.length; i++) {
                Field f = fields[i];
                if (f.getType() == EntityDataAccessor.class && f.getName().contains("CITADEL_DATA")) {
                    f.setAccessible(true);
                    Object val = f.get(null);
                    if (val instanceof EntityDataAccessor<?> acc) {
                        prts$citadelAccessor = (EntityDataAccessor<CompoundTag>) acc;
                        break;
                    }
                }
            }
            if (prts$citadelAccessor == null) {
                Class<?> iface = Class.forName(
                    "com.github.alexthe666.citadel.server.entity.ICitadelDataEntity", false, loader);
                Method method = iface.getMethod("getCitadelEntityData");
                MethodHandle mh = MethodHandles.publicLookup().unreflect(method)
                    .asType(MethodType.methodType(CompoundTag.class, Object.class));
                prts$citadelIface = iface;
                prts$getCitadelDataMh = mh;
            }
        } catch (Throwable ignored) {
        } finally {
            prts$citadelResolved = true;
        }
    }

    @Inject(
        method = "onLivingTick(Lnet/neoforged/neoforge/event/tick/EntityTickEvent$Post;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$skipUnarmoredNoCitadelLiving(EntityTickEvent.Post event, CallbackInfo ci) {
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity living)) {
            ci.cancel();
            return;
        }
        if (living instanceof Player || living instanceof Pufferfish) {
            return;
        }
        if (!living.getItemBySlot(EquipmentSlot.FEET).isEmpty()
            || !living.getItemBySlot(EquipmentSlot.LEGS).isEmpty()
            || !living.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
            || !living.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
            return;
        }
        prts$ensureCitadelResolved(living.getClass().getClassLoader());
        EntityDataAccessor<CompoundTag> accessor = prts$citadelAccessor;
        if (accessor != null) {
            CompoundTag tag = living.getEntityData().get(accessor);
            if (tag == null || tag.isEmpty()) {
                ci.cancel();
            }
            return;
        }
        MethodHandle getter = prts$getCitadelDataMh;
        Class<?> iface = prts$citadelIface;
        if (getter == null || iface == null || !iface.isInstance(living)) {
            return;
        }
        try {
            Object target = living;
            CompoundTag tag = (CompoundTag) getter.invokeExact(target);
            if (tag == null || tag.isEmpty()) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
        }
    }
}
