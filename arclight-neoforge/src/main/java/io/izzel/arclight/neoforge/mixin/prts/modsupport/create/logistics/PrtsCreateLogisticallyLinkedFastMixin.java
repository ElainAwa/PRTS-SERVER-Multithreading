/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.google.common.cache.Cache;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.UUID;

/** Eliminates LinkedList and Stream allocations in LogisticallyLinkedBehaviour.getAllPresent(). */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour", remap = false)
public abstract class PrtsCreateLogisticallyLinkedFastMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Shadow(remap = false)
    @Final
    private static Cache<UUID, Cache<Integer, WeakReference<Object>>> LINKS;

    @Shadow(remap = false)
    @Final
    private static Cache<UUID, Cache<Integer, WeakReference<Object>>> CLIENT_LINKS;

    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static volatile MethodHandle prts$isValidLink;
    @Unique
    private static volatile MethodHandle prts$getRedstonePower;

    @WrapMethod(method = "getAllPresent(Ljava/util/UUID;ZZ)Ljava/util/Collection;", remap = false)
    private static Collection<Object> prts$fastGetAllPresent(
        UUID freq, boolean sortByPriority, boolean clientSide, Operation<Collection<Object>> original) {
        if (!KernelSettings.modParallelFast() || freq == null) {
            return original.call(freq, sortByPriority, clientSide);
        }
        Cache<Integer, WeakReference<Object>> cache = (clientSide ? CLIENT_LINKS : LINKS).getIfPresent(freq);
        if (cache == null) {
            return Collections.emptyList();
        }
        Collection<WeakReference<Object>> values = cache.asMap().values();
        if (values.isEmpty()) {
            return Collections.emptyList();
        }
        ArrayList<Object> out = new ArrayList<>(values.size());
        try {
            for (WeakReference<Object> ref : values) {
                if (ref == null) {
                    continue;
                }
                Object link = ref.get();
                if (link == null) {
                    continue;
                }
                prts$ensureHandles(link.getClass().getClassLoader());
                MethodHandle validHandle = prts$isValidLink;
                if (validHandle == null || (sortByPriority && prts$getRedstonePower == null)) {
                    return original.call(freq, sortByPriority, clientSide);
                }
                if ((boolean) validHandle.invokeExact(link)) {
                    out.add(link);
                }
            }
            if (out.isEmpty()) {
                return Collections.emptyList();
            }
            MethodHandle powerHandle = prts$getRedstonePower;
            if (sortByPriority && out.size() > 1) {
                out.sort((a, b) -> {
                    try {
                        int pa = (int) powerHandle.invokeExact(a);
                        int pb = (int) powerHandle.invokeExact(b);
                        return Integer.compare(pa, pb);
                    } catch (Throwable ex) {
                        throw new RuntimeException(ex);
                    }
                });
            }
            return out;
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ignored) {
            return original.call(freq, sortByPriority, clientSide);
        }
    }

    @Unique
    private static void prts$ensureHandles(ClassLoader loader) {
        if (prts$handlesResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handlesResolved) {
                return;
            }
            try {
                Class<?> cls = Class.forName(
                    "com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour",
                    false,
                    loader
                );
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                prts$isValidLink = lookup.unreflect(cls.getMethod("isValidLink", cls))
                    .asType(MethodType.methodType(boolean.class, Object.class));
                Field fPower = cls.getField("redstonePower");
                prts$getRedstonePower = lookup.unreflectGetter(fPower)
                    .asType(MethodType.methodType(int.class, Object.class));
            } catch (Throwable ignored) {
                prts$isValidLink = null;
                prts$getRedstonePower = null;
            } finally {
                prts$handlesResolved = true;
            }
        }
    }
}
