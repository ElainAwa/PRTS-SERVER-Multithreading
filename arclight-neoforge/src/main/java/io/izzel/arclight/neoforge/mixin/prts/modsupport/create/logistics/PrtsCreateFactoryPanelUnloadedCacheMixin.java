/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** Provides a thread-safe per-level tick cache for FactoryPanelBehaviour.getUnloadedLinks() at
 * priority 500 so parallel factory panels bypass unsynchronized addon caches safely. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour",
    priority = 500,
    remap = false
)
public abstract class PrtsCreateFactoryPanelUnloadedCacheMixin {

    @Unique
    private static final Object PRTS_INIT_LOCK = new Object();
    @Unique
    private static final Map<Level, PrtsModConcurrency.TickScopedUuidIntCache> PRTS_UNLOADED_CACHES =
        Collections.synchronizedMap(new WeakHashMap<>());
    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static volatile MethodHandle prts$getWorld;
    @Unique
    private static volatile MethodHandle prts$getUnloadedLinkCount;
    @Unique
    private static volatile Object prts$logisticsManager;

    @Shadow(remap = false)
    public UUID network;

    @Inject(method = "getUnloadedLinks()I", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$threadSafeUnloadedLinksCache(CallbackInfoReturnable<Integer> cir) {
        if (!KernelSettings.modParallelFast() || this.network == null) {
            return;
        }
        prts$ensureHandles(this.getClass());
        MethodHandle getWorld = prts$getWorld;
        MethodHandle getCount = prts$getUnloadedLinkCount;
        Object logistics = prts$logisticsManager;
        if (getWorld == null || getCount == null || logistics == null) {
            return;
        }
        Level level;
        try {
            level = (Level) getWorld.invokeExact((Object) this);
        } catch (Throwable ignored) {
            return;
        }
        if (level == null || level.isClientSide) {
            return;
        }
        PrtsModConcurrency.TickScopedUuidIntCache cache =
            PRTS_UNLOADED_CACHES.computeIfAbsent(level, ignored -> new PrtsModConcurrency.TickScopedUuidIntCache());
        long gameTime = level.getGameTime();
        ConcurrentHashMap<UUID, Integer> counts = cache.mapForTick(gameTime);
        Integer cached = counts.get(this.network);
        if (cached != null) {
            cir.setReturnValue(cached.intValue());
            return;
        }
        try {
            int computed = (int) getCount.invokeExact(logistics, this.network);
            counts.put(this.network, computed);
            cir.setReturnValue(computed);
        } catch (Throwable ignored) {
            // Fall through to vanilla implementation on unexpected handle failure.
        }
    }

    @Unique
    private static void prts$ensureHandles(Class<?> ownerClass) {
        if (prts$handlesResolved) {
            return;
        }
        synchronized (PRTS_INIT_LOCK) {
            if (prts$handlesResolved) {
                return;
            }
            try {
                ClassLoader loader = ownerClass.getClassLoader();
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> createClass = Class.forName("com.simibubi.create.Create", false, loader);
                Object logistics = createClass.getField("LOGISTICS").get(null);
                prts$logisticsManager = logistics;
                prts$getWorld = lookup.unreflect(ownerClass.getMethod("getWorld"))
                    .asType(MethodType.methodType(Level.class, Object.class));
                prts$getUnloadedLinkCount = lookup.unreflect(
                        logistics.getClass().getMethod("getUnloadedLinkCount", UUID.class))
                    .asType(MethodType.methodType(int.class, Object.class, UUID.class));
            } catch (Throwable ignored) {
                prts$logisticsManager = null;
                prts$getWorld = null;
                prts$getUnloadedLinkCount = null;
            } finally {
                prts$handlesResolved = true;
            }
        }
    }
}
