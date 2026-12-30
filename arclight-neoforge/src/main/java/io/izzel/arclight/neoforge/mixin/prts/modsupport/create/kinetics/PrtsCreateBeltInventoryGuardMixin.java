/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Replaces BeltInventory lists with lock-coordinated snapshot collections, synchronizes pure local
 * scans and staging drains, and snapshots items before external callbacks to prevent CME across
 * multi-chunk belts without holding locks across external world or inventory calls. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.belt.transport.BeltInventory", remap = false)
public abstract class PrtsCreateBeltInventoryGuardMixin implements PrtsModConcurrency.InventoryMutexBridge {

    @Shadow(remap = false)
    @Final
    @Mutable
    private List<Object> items;

    @Shadow(remap = false)
    @Final
    @Mutable
    List<Object> toInsert;

    @Shadow(remap = false)
    @Final
    @Mutable
    List<Object> toRemove;

    @Unique
    private Object prts$mutex;

    @Unique
    private static volatile Field prts$beltField;

    @Unique
    private static volatile MethodHandle prts$insertHandle;

    @Unique
    private static volatile MethodHandle prts$notifyUpdateHandle;

    @Unique
    private Object prts$lock() {
        Object lock = this.prts$mutex;
        return lock != null ? lock : this;
    }

    @Override
    public Object prts$inventoryMutex() {
        return prts$lock();
    }

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useSynchronizedStagingLists(CallbackInfo ci) {
        Object lock = new Object();
        this.prts$mutex = lock;
        this.items = new PrtsModConcurrency.LockedBeltItemsList<>(lock, this.items);
        this.toInsert = new PrtsModConcurrency.LockedSnapshotStagingList<>(lock, this.toInsert);
        this.toRemove = new PrtsModConcurrency.LockedSnapshotStagingList<>(lock, this.toRemove);
    }

    @WrapMethod(method = "canInsertAtFromSide(ILnet/minecraft/core/Direction;)Z", remap = false)
    private boolean prts$syncCanInsertAtFromSide(int slot, Direction side, Operation<Boolean> original) {
        synchronized (prts$lock()) {
            return original.call(slot, side);
        }
    }

    @WrapMethod(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V", remap = false)
    private void prts$syncRead(CompoundTag nbt, HolderLookup.Provider registries, Operation<Void> original) {
        synchronized (prts$lock()) {
            original.call(nbt, registries);
        }
    }

    @WrapMethod(method = "write(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;", remap = false)
    private CompoundTag prts$syncWrite(HolderLookup.Provider registries, Operation<CompoundTag> original) {
        synchronized (prts$lock()) {
            prts$drainStagingAtomically(false);
            return original.call(registries);
        }
    }

    @WrapOperation(
        method = "tick()V",
        at = @At(value = "INVOKE", target = "Ljava/util/Collections;reverse(Ljava/util/List;)V"),
        remap = false)
    private void prts$syncReverseItems(List<?> list, Operation<Void> original) {
        synchronized (prts$lock()) {
            original.call(list);
        }
    }

    @WrapOperation(
        method = {
            "getStackAtOffset(I)Lcom/simibubi/create/content/kinetics/belt/transport/TransportedItemStack;",
            "applyToEachWithin"
        },
        at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"),
        remap = false)
    private Iterator<Object> prts$snapshotItemsIterator(List<Object> list, Operation<Iterator<Object>> original) {
        if (list == this.items && list instanceof PrtsModConcurrency.LockedBeltItemsList<Object> guarded) {
            return guarded.snapshotIterator();
        }
        return original.call(list);
    }

    @Inject(method = "tick()V", at = @At("HEAD"), remap = false)
    private void prts$atomicDrainBeforeTick(CallbackInfo ci) {
        prts$drainStagingAtomically(true);
    }

    @Unique
    private void prts$drainStagingAtomically(boolean notifyBelt) {
        Object lock = prts$lock();
        List<Object> pendingInsert = prts$drainList(this.toInsert, lock);
        List<Object> pendingRemove = prts$drainList(this.toRemove, lock);
        if (pendingInsert == null && pendingRemove == null) {
            return;
        }
        synchronized (lock) {
            if (pendingInsert != null) {
                MethodHandle insertMh = prts$resolveInsertHandle(this.getClass());
                if (insertMh != null) {
                    Object self = this;
                    for (int i = 0, n = pendingInsert.size(); i < n; i++) {
                        try {
                            insertMh.invoke(self, pendingInsert.get(i));
                        } catch (Throwable thrown) {
                            if (thrown instanceof RuntimeException re) {
                                throw re;
                            }
                            throw new RuntimeException(thrown);
                        }
                    }
                } else {
                    this.toInsert.addAll(0, pendingInsert);
                }
            }
            if (pendingRemove != null) {
                this.items.removeAll(pendingRemove);
            }
        }
        if (notifyBelt) {
            Object beltObj = prts$readBeltField(this);
            if (beltObj != null) {
                MethodHandle notifyMh = prts$resolveNotifyHandle(beltObj.getClass());
                if (notifyMh != null) {
                    try {
                        notifyMh.invoke(beltObj);
                    } catch (Throwable thrown) {
                        if (thrown instanceof RuntimeException re) {
                            throw re;
                        }
                        throw new RuntimeException(thrown);
                    }
                }
            }
        }
    }

    @Unique
    private static List<Object> prts$drainList(List<Object> list, Object lock) {
        if (list instanceof PrtsModConcurrency.LockedSnapshotStagingList<Object> staging) {
            return staging.drainAtomically();
        }
        synchronized (lock) {
            if (list.isEmpty()) {
                return null;
            }
            List<Object> drained = new ArrayList<>(list);
            list.clear();
            return drained;
        }
    }

    @Unique
    private static Object prts$readBeltField(Object self) {
        Field f = prts$beltField;
        if (f == null) {
            try {
                f = self.getClass().getDeclaredField("belt");
                f.setAccessible(true);
                prts$beltField = f;
            } catch (Throwable ignored) {
                return null;
            }
        }
        try {
            return f.get(self);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Unique
    private static MethodHandle prts$resolveInsertHandle(Class<?> inventoryClass) {
        MethodHandle cached = prts$insertHandle;
        if (cached != null) {
            return cached;
        }
        try {
            for (Method m : inventoryClass.getDeclaredMethods()) {
                if ("insert".equals(m.getName()) && m.getParameterCount() == 1) {
                    m.setAccessible(true);
                    MethodHandle mh = MethodHandles.lookup().unreflect(m);
                    prts$insertHandle = mh;
                    return mh;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Unique
    private static MethodHandle prts$resolveNotifyHandle(Class<?> beltClass) {
        MethodHandle cached = prts$notifyUpdateHandle;
        if (cached != null) {
            return cached;
        }
        try {
            Method m = beltClass.getMethod("notifyUpdate");
            MethodHandle mh = MethodHandles.lookup().unreflect(m);
            prts$notifyUpdateHandle = mh;
            return mh;
        } catch (Throwable ignored) {
        }
        return null;
    }
}
