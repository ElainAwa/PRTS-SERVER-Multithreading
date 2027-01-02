/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps;
import org.apache.commons.lang3.mutable.MutableInt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/** Makes Create TickBasedCache lock-free and thread-safe, and adds bounded per-key single-flight
 * coalescing for periodic caches to prevent multi-worker cache-miss stampedes. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.utility.TickBasedCache", remap = false)
public abstract class PrtsCreateTickBasedCacheConcurrentMixin {

    @Unique
    private static final long PRTS_FOLLOWER_TIMEOUT_MS = 50L;

    @Shadow(remap = false)
    private Map<Object, MutableInt> timestamps;

    @Shadow(remap = false)
    private ConcurrentHashMap<Object, Object> map;

    @Shadow(remap = false)
    private int ticksUntilTimeout;

    @Shadow(remap = false)
    private boolean resetTimerOnAccess;

    @Shadow(remap = false)
    public abstract int ticks();

    @Shadow(remap = false)
    public abstract Object getIfPresent(Object key);

    @Unique
    private final ConcurrentHashMap<Object, PrtsModConcurrency.CacheInFlightSlot> prts$inFlight =
        new ConcurrentHashMap<>();

    @Unique
    private final AtomicLong prts$invalidateGen = new AtomicLong();

    @Inject(method = "<init>(IZZ)V", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentTimestamps(
        int ticksUntilTimeout, boolean resetTimerOnAccess, boolean clientSide, CallbackInfo ci) {
        if (!(this.timestamps instanceof ConcurrentHashMap)) {
            this.timestamps = this.timestamps == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.timestamps);
        }
    }

    @Inject(method = "invalidate(Ljava/lang/Object;)V", at = @At("HEAD"), remap = false)
    private void prts$bumpGenOnInvalidate(Object key, CallbackInfo ci) {
        this.prts$invalidateGen.incrementAndGet();
    }

    @Inject(method = "invalidateAll(Ljava/lang/Iterable;)V", at = @At("HEAD"), remap = false)
    private void prts$bumpGenOnInvalidateIterable(Iterable<?> keys, CallbackInfo ci) {
        this.prts$invalidateGen.incrementAndGet();
    }

    @Inject(method = "invalidateAll()V", at = @At("HEAD"), remap = false)
    private void prts$bumpGenOnInvalidateAll(CallbackInfo ci) {
        this.prts$invalidateGen.incrementAndGet();
    }

    @WrapMethod(method = "get(Ljava/lang/Object;Ljava/util/concurrent/Callable;)Ljava/lang/Object;", remap = false)
    private Object prts$coalescedGet(Object key, Callable<?> loader, Operation<Object> original)
        throws ExecutionException {
        if (!KernelSettings.modParallelFast()) {
            return original.call(key, loader);
        }
        return PrtsModConcurrency.getOrCoalesceCache(
            key,
            loader,
            this.ticksUntilTimeout,
            this::getIfPresent,
            this::prts$publishValue,
            this.prts$inFlight,
            this.prts$invalidateGen,
            PrtsCreateTickBasedCacheConcurrentMixin::prts$isControlledKernelSignal,
            () -> original.call(key, loader),
            PRTS_FOLLOWER_TIMEOUT_MS);
    }

    @Unique
    private void prts$publishValue(Object key, Object value) {
        this.map.put(key, value);
        this.timestamps.put(key, new MutableInt(this.ticks()));
    }

    @Unique
    private static boolean prts$isControlledKernelSignal(Throwable thrown) {
        return PrtsWorldWriteTaps.isControlledSignal(thrown)
            || ModWaveScope.unwrapCrossIslandWrite(thrown) != null
            || OwnerReadDemand.unwrapColdChunkPending(thrown) != null;
    }

    @WrapMethod(method = "getIfPresent(Ljava/lang/Object;)Ljava/lang/Object;", remap = false)
    private Object prts$lockFreeGetIfPresent(Object key, Operation<Object> original) {
        if (key == null) {
            return null;
        }
        MutableInt ts = this.timestamps.get(key);
        if (ts == null) {
            return null;
        }
        int now = this.ticks();
        if (ts.intValue() < now - this.ticksUntilTimeout) {
            if (this.timestamps.remove(key, ts)) {
                this.map.remove(key);
            }
            return null;
        }
        if (this.resetTimerOnAccess) {
            this.timestamps.put(key, new MutableInt(now));
        }
        return this.map.get(key);
    }

    @WrapMethod(method = "cleanUp()V", remap = false)
    private void prts$concurrentCleanUp(Operation<Void> original) {
        int now = this.ticks();
        int cutoff = now - this.ticksUntilTimeout;
        this.timestamps.entrySet().removeIf(entry -> {
            MutableInt v = entry.getValue();
            if (v == null || v.intValue() < cutoff) {
                this.map.remove(entry.getKey());
                return true;
            }
            if (this.resetTimerOnAccess) {
                entry.setValue(new MutableInt(now));
            }
            return false;
        });
    }
}
