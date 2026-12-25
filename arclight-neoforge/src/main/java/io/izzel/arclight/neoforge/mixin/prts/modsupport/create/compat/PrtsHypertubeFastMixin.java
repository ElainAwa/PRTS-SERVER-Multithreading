/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import io.izzel.arclight.neoforge.mixin.prts.modsupport.general.PrtsEntityPersistentDataAccessor;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.util.Map;

/** Fast-paths Hypertube ModServerEvents.onEntityTick for non-player server living entities when no
 * active travel entry or hypertube_travel tag exists, avoiding config lookups and NBT allocation. */
@LoadIfMod(modid = "create_hypertube", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.pedrorok.hypertube.events.ModServerEvents", remap = false)
public abstract class PrtsHypertubeFastMixin {

    @org.spongepowered.asm.mixin.Shadow(remap = false)
    public static void onEntityTick(EntityTickEvent.Pre event) {
        throw new AssertionError();
    }

    @Unique
    private static volatile Map<?, ?> prts$travelDataMap;

    @Unique
    private static volatile boolean prts$travelMapResolved;

    @Unique
    private static Map<?, ?> prts$resolveTravelDataMap(ClassLoader loader) {
        if (prts$travelMapResolved) {
            return prts$travelDataMap;
        }
        try {
            Class<?> mgr = Class.forName("com.pedrorok.hypertube.core.travel.TravelManager", false, loader);
            Field field = mgr.getDeclaredField("travelDataMap");
            field.setAccessible(true);
            Object val = field.get(null);
            if (val instanceof Map<?, ?> map) {
                prts$travelDataMap = map;
            }
        } catch (Throwable ignored) {
        } finally {
            prts$travelMapResolved = true;
        }
        return prts$travelDataMap;
    }

    @Inject(
        method = "onEntityTick(Lnet/neoforged/neoforge/event/tick/EntityTickEvent$Pre;)V",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$skipIdleNonPlayerEntity(EntityTickEvent.Pre event, CallbackInfo ci) {
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity living)) {
            ci.cancel();
            return;
        }
        if (living instanceof Player || living.level().isClientSide) {
            return;
        }
        Map<?, ?> map = prts$resolveTravelDataMap(living.getClass().getClassLoader());
        if (map == null) {
            return;
        }
        boolean inTravelMap;
        synchronized (map) {
            inTravelMap = !map.isEmpty() && map.containsKey(living.getUUID());
        }
        if (inTravelMap) {
            if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.active()) {
                // Escalate active tube travellers safely to host so non-concurrent travelDataMap
                // mutations never race with worker reads.
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.callOnHost(() -> {
                    onEntityTick(event);
                    return null;
                });
                ci.cancel();
            }
            return;
        }
        CompoundTag raw = ((PrtsEntityPersistentDataAccessor) living).prts$getRawPersistentData();
        if (raw == null || !raw.getBoolean("hypertube_travel")) {
            ci.cancel();
        }
    }
}
