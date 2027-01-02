/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency.LockCallbackDeferral;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.function.Function;
import java.util.function.Predicate;

/** Synchronizes Create ItemHelper simulate-and-extract helpers when targeting a shared
 * InventoryMutexBridge wrapper and replaces EXACTLY mode's recursive Predicate.and rescan with
 * an O(S) first-appearance exact extraction algorithm. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.item.ItemHelper", remap = false)
public abstract class PrtsCreateItemHelperConcurrentMixin {

    @WrapMethod(
        method = "extract(Lnet/neoforged/neoforge/items/IItemHandler;Ljava/util/function/Predicate;Lcom/simibubi/create/foundation/item/ItemHelper$ExtractionCountMode;IZ)Lnet/minecraft/world/item/ItemStack;",
        remap = false
    )
    private static ItemStack prts$atomicExtractMode(
        IItemHandler inv, Predicate<ItemStack> test, @Coerce Object mode, int amount, boolean simulate,
        Operation<ItemStack> original) {
        if (inv instanceof PrtsModConcurrency.InventoryMutexBridge bridge) {
            Object mutex = bridge.prts$inventoryMutex();
            if (mutex != null) {
                LockCallbackDeferral.enter();
                try {
                    synchronized (mutex) {
                        return prts$dispatchExtractMode(inv, test, mode, amount, simulate, original);
                    }
                } finally {
                    LockCallbackDeferral.exitAndDrain();
                }
            }
        }
        return prts$dispatchExtractMode(inv, test, mode, amount, simulate, original);
    }

    @Unique
    private static ItemStack prts$dispatchExtractMode(
        IItemHandler inv, Predicate<ItemStack> test, Object mode, int amount, boolean simulate,
        Operation<ItemStack> original) {
        if (KernelSettings.modParallelFast() && inv != null && test != null
            && mode instanceof Enum<?> e && "EXACTLY".equals(e.name())) {
            return PrtsModConcurrency.extractExactly(
                inv, inv.getSlots(), inv::getStackInSlot, inv::extractItem, test, amount, simulate);
        }
        return original.call(inv, test, mode, amount, simulate);
    }

    @WrapMethod(
        method = "extract(Lnet/neoforged/neoforge/items/IItemHandler;Ljava/util/function/Predicate;Ljava/util/function/Function;Z)Lnet/minecraft/world/item/ItemStack;",
        remap = false
    )
    private static ItemStack prts$atomicExtractFunction(
        IItemHandler inv, Predicate<ItemStack> test, Function<ItemStack, Integer> amountFunction, boolean simulate,
        Operation<ItemStack> original) {
        if (inv instanceof PrtsModConcurrency.InventoryMutexBridge bridge) {
            Object mutex = bridge.prts$inventoryMutex();
            if (mutex != null) {
                LockCallbackDeferral.enter();
                try {
                    synchronized (mutex) {
                        return original.call(inv, test, amountFunction, simulate);
                    }
                } finally {
                    LockCallbackDeferral.exitAndDrain();
                }
            }
        }
        return original.call(inv, test, amountFunction, simulate);
    }
}
