/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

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
import java.util.concurrent.locks.ReentrantLock;

/** Synchronizes PackagerItemHandler slot access under its owning PackagerBlockEntity lock
 * so parallel hopper, chute, or funnel interactions never race on heldBox or queuedExitingPackages. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packager.PackagerItemHandler", remap = false)
public abstract class PrtsCreatePackagerItemHandlerMixin implements PrtsModConcurrency.PackagerHandlerLockBridge {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static volatile boolean prts$handleResolved;
    @Unique
    private static volatile MethodHandle prts$getBlockEntityField;

    @WrapMethod(method = "getStackInSlot(I)Lnet/minecraft/world/item/ItemStack;", remap = false)
    private ItemStack prts$lockedGetStackInSlot(int slot, Operation<ItemStack> original) {
        ReentrantLock lock = prts$ownerLock();
        if (lock == null) {
            return original.call(slot);
        }
        if (LockCallbackDeferral.hasOuterLock() && !lock.isHeldByCurrentThread()) {
            if (!lock.tryLock()) {
                return ItemStack.EMPTY;
            }
        } else {
            lock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            return original.call(slot);
        } finally {
            lock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "setStackInSlot(ILnet/minecraft/world/item/ItemStack;)V", remap = false)
    private void prts$lockedSetStackInSlot(int slot, ItemStack stack, Operation<Void> original) {
        ReentrantLock lock = prts$ownerLock();
        if (lock == null) {
            original.call(slot, stack);
            return;
        }
        if (LockCallbackDeferral.hasOuterLock() && !lock.isHeldByCurrentThread()) {
            if (!lock.tryLock()) {
                LockCallbackDeferral.defer(() -> {
                    lock.lock();
                    LockCallbackDeferral.enter();
                    try {
                        original.call(slot, stack);
                    } finally {
                        lock.unlock();
                        LockCallbackDeferral.exitAndDrain();
                    }
                });
                return;
            }
        } else {
            lock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            original.call(slot, stack);
        } finally {
            lock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "insertItem(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;", remap = false)
    private ItemStack prts$lockedInsertItem(
        int slot, ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        PrtsModConcurrency.PackagerReservationBridge bridge = prts$packagerBridge();
        if (bridge == null) {
            return original.call(slot, stack, simulate);
        }
        ReentrantLock lock = bridge.prts$packagerLock();
        if (LockCallbackDeferral.hasOuterLock() && !lock.isHeldByCurrentThread()) {
            if (!lock.tryLock()) {
                return stack;
            }
        } else {
            lock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            Object vaultMutex = bridge.prts$targetInventoryMutex();
            if (vaultMutex != null) {
                synchronized (vaultMutex) {
                    return original.call(slot, stack, simulate);
                }
            }
            return original.call(slot, stack, simulate);
        } finally {
            lock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;", remap = false)
    private ItemStack prts$lockedExtractItem(
        int slot, int amount, boolean simulate, Operation<ItemStack> original) {
        ReentrantLock lock = prts$ownerLock();
        if (lock == null) {
            return original.call(slot, amount, simulate);
        }
        if (LockCallbackDeferral.hasOuterLock() && !lock.isHeldByCurrentThread()) {
            if (!lock.tryLock()) {
                return ItemStack.EMPTY;
            }
        } else {
            lock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            return original.call(slot, amount, simulate);
        } finally {
            lock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @Override
    public PrtsModConcurrency.PackagerReservationBridge prts$packagerBridge() {
        prts$ensureHandle(this.getClass());
        MethodHandle getter = prts$getBlockEntityField;
        if (getter == null) {
            return null;
        }
        try {
            Object be = getter.invokeExact((Object) this);
            if (be instanceof PrtsModConcurrency.PackagerReservationBridge bridge) {
                return bridge;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Unique
    private ReentrantLock prts$ownerLock() {
        PrtsModConcurrency.PackagerReservationBridge bridge = prts$packagerBridge();
        return bridge == null ? null : bridge.prts$packagerLock();
    }

    @Unique
    private static void prts$ensureHandle(Class<?> ownerClass) {
        if (prts$handleResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handleResolved) {
                return;
            }
            try {
                Field f = ownerClass.getDeclaredField("blockEntity");
                f.setAccessible(true);
                prts$getBlockEntityField = MethodHandles.lookup().unreflectGetter(f)
                    .asType(MethodType.methodType(Object.class, Object.class));
            } catch (Throwable ignored) {
                prts$getBlockEntityField = null;
            } finally {
                prts$handleResolved = true;
            }
        }
    }
}
