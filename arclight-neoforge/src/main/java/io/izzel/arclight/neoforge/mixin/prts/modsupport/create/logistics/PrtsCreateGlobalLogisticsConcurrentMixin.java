/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Backs GlobalLogisticsManager.logisticsNetworks with ConcurrentHashMap and makes promise-queue
 * lookups single-read null-safe so concurrent logistics blocks never race with network removal. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.GlobalLogisticsManager", remap = false)
public abstract class PrtsCreateGlobalLogisticsConcurrentMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static volatile boolean prts$promiseFieldResolved;
    @Unique
    private static volatile Field prts$panelPromisesField;
    @Unique
    private static volatile java.lang.reflect.Method prts$isEmptyMethod;

    @Shadow(remap = false)
    public Map<UUID, Object> logisticsNetworks;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentNetworksCtor(CallbackInfo ci) {
        prts$ensureConcurrentMap();
    }

    @Inject(method = "levelLoaded(Lnet/minecraft/world/level/LevelAccessor;)V", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentNetworksLoaded(LevelAccessor level, CallbackInfo ci) {
        prts$ensureConcurrentMap();
    }

    @Unique
    private void prts$ensureConcurrentMap() {
        if (!(this.logisticsNetworks instanceof ConcurrentHashMap)) {
            this.logisticsNetworks = this.logisticsNetworks == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.logisticsNetworks);
        }
    }

    @WrapMethod(
        method = "getQueuedPromises(Ljava/util/UUID;)Lcom/simibubi/create/content/logistics/packagerLink/RequestPromiseQueue;",
        remap = false
    )
    @Coerce
    private Object prts$nullSafeGetQueuedPromises(UUID networkId, Operation<Object> original) {
        if (networkId == null) {
            return null;
        }
        Object network = this.logisticsNetworks.get(networkId);
        if (network == null) {
            return null;
        }
        prts$ensurePromiseReflection(network.getClass());
        Field f = prts$panelPromisesField;
        if (f == null) {
            return original.call(networkId);
        }
        try {
            return f.get(network);
        } catch (IllegalAccessException ignored) {
            return original.call(networkId);
        }
    }

    @WrapMethod(method = "hasQueuedPromises(Ljava/util/UUID;)Z", remap = false)
    private boolean prts$nullSafeHasQueuedPromises(UUID networkId, Operation<Boolean> original) {
        if (networkId == null) {
            return false;
        }
        Object network = this.logisticsNetworks.get(networkId);
        if (network == null) {
            return false;
        }
        prts$ensurePromiseReflection(network.getClass());
        Field f = prts$panelPromisesField;
        java.lang.reflect.Method mEmpty = prts$isEmptyMethod;
        if (f == null || mEmpty == null) {
            return original.call(networkId);
        }
        try {
            Object queue = f.get(network);
            return queue != null && !((Boolean) mEmpty.invoke(queue));
        } catch (Throwable ignored) {
            return original.call(networkId);
        }
    }

    @Unique
    private static void prts$ensurePromiseReflection(Class<?> networkClass) {
        if (prts$promiseFieldResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$promiseFieldResolved) {
                return;
            }
            try {
                Field f = networkClass.getField("panelPromises");
                java.lang.reflect.Method m = f.getType().getMethod("isEmpty");
                prts$panelPromisesField = f;
                prts$isEmptyMethod = m;
            } catch (Throwable ignored) {
                prts$panelPromisesField = null;
                prts$isEmptyMethod = null;
            } finally {
                prts$promiseFieldResolved = true;
            }
        }
    }
}
