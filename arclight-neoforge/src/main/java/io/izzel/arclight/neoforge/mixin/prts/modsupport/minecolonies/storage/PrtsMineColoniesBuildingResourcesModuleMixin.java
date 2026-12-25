/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/** Backs BuildingResourcesModule tables with concurrent collections and serializes resource
 * mutations so couriers and view sync never race with builder resource updates or resets. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.buildings.modules.BuildingResourcesModule", remap = false)
public abstract class PrtsMineColoniesBuildingResourcesModuleMixin {

    @Shadow(remap = false)
    private Map<String, Object> neededResources;

    @Shadow(remap = false)
    private Deque<Object> buckets;

    @Unique
    private final Object prts$resourceLock = new Object();

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentResourceCollections(CallbackInfo ci) {
        if (!(this.neededResources instanceof ConcurrentHashMap)) {
            this.neededResources = this.neededResources == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.neededResources);
        }
        if (!(this.buckets instanceof ConcurrentLinkedDeque)) {
            this.buckets = this.buckets == null
                ? new ConcurrentLinkedDeque<>() : new ConcurrentLinkedDeque<>(this.buckets);
        }
    }

    @WrapMethod(method = "addNeededResource(Lnet/minecraft/world/item/ItemStack;I)V", remap = false)
    private void prts$syncAddNeededResource(ItemStack res, int amount, Operation<Void> original) {
        synchronized (this.prts$resourceLock) {
            original.call(res, amount);
        }
    }

    @WrapMethod(method = "reduceNeededResource(Lnet/minecraft/world/item/ItemStack;I)V", remap = false)
    private void prts$syncReduceNeededResource(ItemStack res, int amount, Operation<Void> original) {
        synchronized (this.prts$resourceLock) {
            original.call(res, amount);
        }
    }

    @WrapMethod(method = "resetNeededResources()V", remap = false)
    private void prts$syncResetNeededResources(Operation<Void> original) {
        synchronized (this.prts$resourceLock) {
            original.call();
            if (!(this.neededResources instanceof ConcurrentHashMap)) {
                this.neededResources = this.neededResources == null
                    ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.neededResources);
            }
        }
    }

    @WrapMethod(
        method = "getRequiredResources()Lcom/minecolonies/core/colony/buildings/utils/BuilderBucket;",
        remap = false
    )
    @Coerce
    private Object prts$syncGetRequiredResources(Operation<Object> original) {
        synchronized (this.prts$resourceLock) {
            return original.call();
        }
    }
}
