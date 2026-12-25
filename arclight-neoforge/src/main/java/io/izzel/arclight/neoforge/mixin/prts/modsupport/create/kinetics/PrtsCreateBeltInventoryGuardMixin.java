/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Synchronizes Create BeltInventory staging queues and drains them atomically before tick/write so
 * concurrent belt insertions or removals cannot corrupt LinkedList nodes, drop items, or duplicate. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.belt.transport.BeltInventory", remap = false)
public abstract class PrtsCreateBeltInventoryGuardMixin {

    @Shadow(remap = false)
    @Final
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
    private static volatile Field prts$beltField;

    @Unique
    private static volatile MethodHandle prts$insertHandle;

    @Unique
    private static volatile MethodHandle prts$notifyUpdateHandle;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useSynchronizedStagingLists(CallbackInfo ci) {
        this.toInsert = Collections.synchronizedList(new ArrayList<>());
        this.toRemove = Collections.synchronizedList(new ArrayList<>());
    }

    @Inject(method = "tick()V", at = @At("HEAD"), remap = false)
    private void prts$atomicDrainBeforeTick(CallbackInfo ci) {
        prts$drainStagingAtomically(true);
    }

    @Inject(method = "write(Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;",
        at = @At("HEAD"), remap = false)
    private void prts$atomicDrainBeforeWrite(HolderLookup.Provider registries,
                                             CallbackInfoReturnable<CompoundTag> cir) {
        prts$drainStagingAtomically(false);
    }

    @Unique
    private void prts$drainStagingAtomically(boolean notifyBelt) {
        List<Object> pendingInsert = null;
        synchronized (this.toInsert) {
            if (!this.toInsert.isEmpty()) {
                pendingInsert = new ArrayList<>(this.toInsert);
                this.toInsert.clear();
            }
        }
        List<Object> pendingRemove = null;
        synchronized (this.toRemove) {
            if (!this.toRemove.isEmpty()) {
                pendingRemove = new ArrayList<>(this.toRemove);
                this.toRemove.clear();
            }
        }
        if (pendingInsert == null && pendingRemove == null) {
            return;
        }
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
                synchronized (this.toInsert) {
                    this.toInsert.addAll(0, pendingInsert);
                }
            }
        }
        if (pendingRemove != null) {
            this.items.removeAll(pendingRemove);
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
