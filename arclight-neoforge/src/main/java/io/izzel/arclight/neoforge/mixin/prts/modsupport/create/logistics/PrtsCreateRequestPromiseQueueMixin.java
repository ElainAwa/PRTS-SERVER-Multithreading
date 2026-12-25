/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.List;

/** Synchronizes every RequestPromiseQueue instance at priority 500 so both Create's promise map
 * and any addon-injected promise total caches remain thread-safe under parallel logistics waves. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.simibubi.create.content.logistics.packagerLink.RequestPromiseQueue",
    priority = 500,
    remap = false
)
public abstract class PrtsCreateRequestPromiseQueueMixin {

    @WrapMethod(method = "add(Lcom/simibubi/create/content/logistics/packagerLink/RequestPromise;)V", remap = false)
    private void prts$syncAdd(@Coerce Object promise, Operation<Void> original) {
        synchronized (this) {
            original.call(promise);
        }
    }

    @WrapMethod(method = "setOnChanged(Ljava/lang/Runnable;)V", remap = false)
    private void prts$syncSetOnChanged(Runnable onChanged, Operation<Void> original) {
        synchronized (this) {
            original.call(onChanged);
        }
    }

    @WrapMethod(method = "getTotalPromisedAndRemoveExpired(Lnet/minecraft/world/item/ItemStack;I)I", remap = false)
    private int prts$syncGetTotalPromised(ItemStack stack, int expiryTime, Operation<Integer> original) {
        synchronized (this) {
            return original.call(stack, expiryTime);
        }
    }

    @WrapMethod(method = "forceClear(Lnet/minecraft/world/item/ItemStack;)V", remap = false)
    private void prts$syncForceClear(ItemStack stack, Operation<Void> original) {
        synchronized (this) {
            original.call(stack);
        }
    }

    @WrapMethod(method = "itemEnteredSystem(Lnet/minecraft/world/item/ItemStack;I)V", remap = false)
    private void prts$syncItemEnteredSystem(ItemStack stack, int amount, Operation<Void> original) {
        synchronized (this) {
            original.call(stack, amount);
        }
    }

    @WrapMethod(method = "flatten(Z)Ljava/util/List;", remap = false)
    private List<Object> prts$syncFlatten(boolean sorted, Operation<List<Object>> original) {
        synchronized (this) {
            return original.call(sorted);
        }
    }

    @WrapMethod(method = "write(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;", remap = false)
    private CompoundTag prts$syncWrite(HolderLookup.Provider registries, Operation<CompoundTag> original) {
        synchronized (this) {
            return original.call(registries);
        }
    }

    @WrapMethod(method = "tick()V", remap = false)
    private void prts$syncTick(Operation<Void> original) {
        synchronized (this) {
            original.call();
        }
    }

    @WrapMethod(method = "isEmpty()Z", remap = false)
    private boolean prts$syncIsEmpty(Operation<Boolean> original) {
        synchronized (this) {
            return original.call();
        }
    }
}
