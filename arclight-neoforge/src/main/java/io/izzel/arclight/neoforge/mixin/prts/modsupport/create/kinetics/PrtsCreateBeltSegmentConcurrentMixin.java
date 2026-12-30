/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency.LockCallbackDeferral;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;

/** Serializes ItemHandlerBeltSegment check-then-act insertItem and extractItem on the parent
 * BeltInventory mutex while deferring block-update callbacks until after lock release so concurrent
 * multi-chunk entity or machine access cannot double-insert, duplicate, or deadlock. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.belt.transport.ItemHandlerBeltSegment", remap = false)
public abstract class PrtsCreateBeltSegmentConcurrentMixin {

    @Unique
    private static volatile MethodHandle prts$beltInventoryGetter;

    @Unique
    private Object prts$beltLock() {
        Object inv = prts$readBeltInventory(this);
        if (inv instanceof PrtsModConcurrency.InventoryMutexBridge bridge) {
            return bridge.prts$inventoryMutex();
        }
        return inv != null ? inv : this;
    }

    @Unique
    private static Object prts$readBeltInventory(Object self) {
        MethodHandle getter = prts$beltInventoryGetter;
        if (getter == null) {
            try {
                Field f = self.getClass().getDeclaredField("beltInventory");
                f.setAccessible(true);
                getter = MethodHandles.lookup().unreflectGetter(f)
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$beltInventoryGetter = getter;
            } catch (Throwable ignored) {
                return null;
            }
        }
        try {
            return getter.invokeExact(self);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @WrapMethod(method = "insertItem(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;", remap = false)
    private ItemStack prts$syncInsertItem(int slot, ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (prts$beltLock()) {
                return original.call(slot, stack, simulate);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;", remap = false)
    private ItemStack prts$syncExtractItem(int slot, int amount, boolean simulate, Operation<ItemStack> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (prts$beltLock()) {
                return original.call(slot, amount, simulate);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }
}
