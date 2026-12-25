/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency.LockCallbackDeferral;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** Makes RedstoneLinkNetworkHandler world maps and link sets concurrent and serializes per-world
 * network mutations at priority 500 so Create redstone links and wildcard addons run safely. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler",
    priority = 500,
    remap = false
)
public abstract class PrtsCreateRedstoneLinkConcurrentMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static final Map<LevelAccessor, Object> PRTS_WORLD_LOCKS =
        Collections.synchronizedMap(new WeakHashMap<>());
    @Unique
    private static volatile boolean prts$keyHandleResolved;
    @Unique
    private static volatile MethodHandle prts$getNetworkKeyHandle;

    @Mutable
    @Final
    @Shadow(remap = false)
    static Map<LevelAccessor, Map<Object, Set<Object>>> connections;

    @Shadow(remap = false)
    public abstract Map<Object, Set<Object>> networksIn(LevelAccessor world);

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useConcurrentWorldConnections(CallbackInfo ci) {
        if (!(connections instanceof ConcurrentHashMap)) {
            connections = connections == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(connections);
        }
    }

    @WrapMethod(method = "onLoadWorld(Lnet/minecraft/world/level/LevelAccessor;)V", remap = false)
    private void prts$concurrentLoadWorld(LevelAccessor world, Operation<Void> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (prts$worldLock(world)) {
                original.call(world);
                Map<Object, Set<Object>> existing = connections.get(world);
                if (!(existing instanceof ConcurrentHashMap)) {
                    connections.put(world, existing == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(existing));
                }
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "onUnloadWorld(Lnet/minecraft/world/level/LevelAccessor;)V", remap = false)
    private void prts$concurrentUnloadWorld(LevelAccessor world, Operation<Void> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (prts$worldLock(world)) {
                original.call(world);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
        PRTS_WORLD_LOCKS.remove(world);
    }

    @WrapMethod(
        method = "getNetworkOf(Lnet/minecraft/world/level/LevelAccessor;Lcom/simibubi/create/content/redstone/link/IRedstoneLinkable;)Ljava/util/Set;",
        remap = false
    )
    private Set<Object> prts$atomicGetNetworkOf(
        LevelAccessor world, @Coerce Object actor, Operation<Set<Object>> original) {
        Map<Object, Set<Object>> networksInWorld = this.networksIn(world);
        if (networksInWorld instanceof ConcurrentHashMap<Object, Set<Object>> concurrentMap && actor != null) {
            prts$ensureKeyHandle(actor.getClass().getClassLoader());
            MethodHandle handle = prts$getNetworkKeyHandle;
            if (handle != null) {
                try {
                    Object key = handle.invokeExact(actor);
                    return concurrentMap.computeIfAbsent(key, ignored -> ConcurrentHashMap.newKeySet());
                } catch (Throwable ignored) {
                    // Fall back to synchronized original lookup if actor method lookup fails.
                }
            }
        }
        LockCallbackDeferral.enter();
        try {
            synchronized (prts$worldLock(world)) {
                return original.call(world, actor);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @Unique
    private static void prts$ensureKeyHandle(ClassLoader loader) {
        if (prts$keyHandleResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$keyHandleResolved) {
                return;
            }
            try {
                Class<?> linkable = Class.forName(
                    "com.simibubi.create.content.redstone.link.IRedstoneLinkable", false, loader);
                prts$getNetworkKeyHandle = MethodHandles.publicLookup()
                    .unreflect(linkable.getMethod("getNetworkKey"))
                    .asType(MethodType.methodType(Object.class, Object.class));
            } catch (Throwable ignored) {
                prts$getNetworkKeyHandle = null;
            } finally {
                prts$keyHandleResolved = true;
            }
        }
    }

    @WrapMethod(
        method = "addToNetwork(Lnet/minecraft/world/level/LevelAccessor;Lcom/simibubi/create/content/redstone/link/IRedstoneLinkable;)V",
        remap = false
    )
    private void prts$syncAddToNetwork(LevelAccessor world, @Coerce Object actor, Operation<Void> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (prts$worldLock(world)) {
                original.call(world, actor);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(
        method = "removeFromNetwork(Lnet/minecraft/world/level/LevelAccessor;Lcom/simibubi/create/content/redstone/link/IRedstoneLinkable;)V",
        remap = false
    )
    private void prts$syncRemoveFromNetwork(LevelAccessor world, @Coerce Object actor, Operation<Void> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (prts$worldLock(world)) {
                original.call(world, actor);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(
        method = "updateNetworkOf(Lnet/minecraft/world/level/LevelAccessor;Lcom/simibubi/create/content/redstone/link/IRedstoneLinkable;)V",
        remap = false
    )
    private void prts$syncUpdateNetworkOf(LevelAccessor world, @Coerce Object actor, Operation<Void> original) {
        LockCallbackDeferral.enter();
        try {
            synchronized (prts$worldLock(world)) {
                original.call(world, actor);
            }
        } finally {
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @Unique
    private static Object prts$worldLock(LevelAccessor world) {
        if (world == null) {
            return PRTS_WORLD_LOCKS;
        }
        return PRTS_WORLD_LOCKS.computeIfAbsent(world, ignored -> new Object());
    }
}
