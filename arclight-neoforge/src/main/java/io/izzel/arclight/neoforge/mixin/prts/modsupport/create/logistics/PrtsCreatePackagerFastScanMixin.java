/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsInventoryEpoch;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Accelerates PackagerBlockEntity.getAvailableItems() over bitmap-backed inventories (such as
 * 1,620-slot ItemVaults) by visiting only non-empty slots in exact ascending slot order. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.simibubi.create.content.logistics.packager.PackagerBlockEntity",
    priority = 1200,
    remap = false
)
public abstract class PrtsCreatePackagerFastScanMixin {

    @Unique
    private static final Object prts$fastScanInitLock = new Object();

    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static volatile MethodHandle prts$getTargetInvField;
    @Unique
    private static volatile MethodHandle prts$getTrackerField;
    @Unique
    private static volatile MethodHandle prts$getAvailableField;
    @Unique
    private static volatile MethodHandle prts$setAvailableField;
    @Unique
    private static volatile MethodHandle prts$invManipGetInventory;
    @Unique
    private static volatile MethodHandle prts$trackerStillWaiting;
    @Unique
    private static volatile MethodHandle prts$trackerAwaitNewVersion;
    @Unique
    private static volatile MethodHandle prts$newInventorySummary;
    @Unique
    private static volatile MethodHandle prts$summaryAddStack;
    @Unique
    private static volatile MethodHandle prts$submitNewArrivals;

    @Inject(
        method = "getAvailableItems()Lcom/simibubi/create/content/logistics/packager/InventorySummary;",
        at = @At("HEAD"),
        cancellable = true,
        remap = false
    )
    private void prts$fastScanNonEmptySlots(CallbackInfoReturnable<Object> cir) {
        if (!KernelSettings.modParallelFast()) {
            return;
        }
        prts$ensureHandles(this.getClass());
        if (!prts$handlesReady()) {
            return;
        }
        try {
            Object targetManip = prts$getTargetInvField.invokeExact((Object) this);
            if (targetManip == null) {
                return;
            }
            IItemHandler targetInv = (IItemHandler) prts$invManipGetInventory.invokeExact(targetManip);
            if (!(targetInv instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp) || !bmp.prts$bitmapReady()) {
                return;
            }
            Object tracker = prts$getTrackerField.invokeExact((Object) this);
            Object previous = prts$getAvailableField.invokeExact((Object) this);
            if (previous != null && tracker != null
                && (boolean) prts$trackerStillWaiting.invokeExact(tracker, targetInv)) {
                cir.setReturnValue(previous);
                return;
            }
            Object summary = prts$newInventorySummary.invokeExact();
            for (int slot = bmp.prts$nextNonEmptySlot(0); slot >= 0; slot = bmp.prts$nextNonEmptySlot(slot + 1)) {
                ItemStack stack = targetInv.getStackInSlot(slot);
                if (!stack.isEmpty()) {
                    prts$summaryAddStack.invokeExact(summary, stack);
                }
            }
            if (tracker != null) {
                prts$trackerAwaitNewVersion.invokeExact(tracker, targetInv);
            }
            prts$submitNewArrivals.invokeExact((Object) this, previous, summary);
            prts$setAvailableField.invokeExact((Object) this, summary);
            cir.setReturnValue(summary);
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ignored) {
            // Fall through to vanilla getAvailableItems on unexpected handle errors.
        }
    }

    @Unique
    private static boolean prts$handlesReady() {
        return prts$getTargetInvField != null
            && prts$getTrackerField != null
            && prts$getAvailableField != null
            && prts$setAvailableField != null
            && prts$invManipGetInventory != null
            && prts$trackerStillWaiting != null
            && prts$trackerAwaitNewVersion != null
            && prts$newInventorySummary != null
            && prts$summaryAddStack != null
            && prts$submitNewArrivals != null;
    }

    @Unique
    private static void prts$ensureHandles(Class<?> ownerClass) {
        if (prts$handlesResolved) {
            return;
        }
        synchronized (prts$fastScanInitLock) {
            if (prts$handlesResolved) {
                return;
            }
            try {
                ClassLoader loader = ownerClass.getClassLoader();
                Class<?> packagerClass = Class.forName(
                    "com.simibubi.create.content.logistics.packager.PackagerBlockEntity", false, loader);
                Class<?> summaryClass = Class.forName(
                    "com.simibubi.create.content.logistics.packager.InventorySummary", false, loader);
                Class<?> invManipClass = Class.forName(
                    "com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour",
                    false, loader);
                Class<?> trackerClass = Class.forName(
                    "com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryTrackerBehaviour",
                    false, loader);

                MethodHandles.Lookup lookup = MethodHandles.lookup();

                Field fTarget = packagerClass.getField("targetInventory");
                prts$getTargetInvField = lookup.unreflectGetter(fTarget)
                    .asType(MethodType.methodType(Object.class, Object.class));

                Field fTracker = packagerClass.getDeclaredField("invVersionTracker");
                fTracker.setAccessible(true);
                prts$getTrackerField = lookup.unreflectGetter(fTracker)
                    .asType(MethodType.methodType(Object.class, Object.class));

                Field fAvail = packagerClass.getDeclaredField("availableItems");
                fAvail.setAccessible(true);
                prts$getAvailableField = lookup.unreflectGetter(fAvail)
                    .asType(MethodType.methodType(Object.class, Object.class));
                prts$setAvailableField = lookup.unreflectSetter(fAvail)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class));

                prts$invManipGetInventory = lookup.unreflect(invManipClass.getMethod("getInventory"))
                    .asType(MethodType.methodType(IItemHandler.class, Object.class));
                prts$trackerStillWaiting = lookup.unreflect(
                        trackerClass.getMethod("stillWaiting", IItemHandler.class))
                    .asType(MethodType.methodType(boolean.class, Object.class, IItemHandler.class));
                prts$trackerAwaitNewVersion = lookup.unreflect(
                        trackerClass.getMethod("awaitNewVersion", IItemHandler.class))
                    .asType(MethodType.methodType(void.class, Object.class, IItemHandler.class));
                prts$newInventorySummary = MethodHandles.publicLookup()
                    .findConstructor(summaryClass, MethodType.methodType(void.class))
                    .asType(MethodType.methodType(Object.class));
                prts$summaryAddStack = lookup.unreflect(summaryClass.getMethod("add", ItemStack.class))
                    .asType(MethodType.methodType(void.class, Object.class, ItemStack.class));

                Method mSubmit = packagerClass.getDeclaredMethod("submitNewArrivals", summaryClass, summaryClass);
                mSubmit.setAccessible(true);
                prts$submitNewArrivals = lookup.unreflect(mSubmit)
                    .asType(MethodType.methodType(void.class, Object.class, Object.class, Object.class));
            } catch (Throwable ignored) {
                prts$submitNewArrivals = null;
            } finally {
                prts$handlesResolved = true;
            }
        }
    }
}
