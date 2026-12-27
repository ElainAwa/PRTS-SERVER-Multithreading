/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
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
import java.util.concurrent.ConcurrentHashMap;

/** Replaces TorquePropagator's world and per-world network maps with ConcurrentHashMap and
 * serializes cold KineticNetwork creation so parallel kinetic workers never overwrite a freshly
 * registered network instance and drop generator capacity. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.TorquePropagator", remap = false)
public abstract class PrtsCreateTorquePropagatorMixin {

    @Unique
    private static final Object PRTS_NETWORK_CREATE_LOCK = new Object();
    @Unique
    private static volatile Field prts$networkField;

    @Shadow(remap = false)
    static Map<LevelAccessor, Map<Long, Object>> networks;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useConcurrentWorldMap(CallbackInfo ci) {
        networks = new ConcurrentHashMap<>();
    }

    @WrapOperation(
        method = "onLoadWorld(Lnet/minecraft/world/level/LevelAccessor;)V",
        at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
        remap = false)
    private Object prts$putConcurrentInnerMap(Map<Object, Object> instance, Object key, Object value,
                                              Operation<Object> original) {
        return original.call(instance, key, new ConcurrentHashMap<>());
    }

    @WrapMethod(method = "lambda$getOrCreateNetworkFor$0(Lnet/minecraft/world/level/LevelAccessor;)Ljava/util/Map;",
        remap = false)
    private static Map<Long, Object> prts$createConcurrentInnerMap(LevelAccessor world,
                                                                   Operation<Map<Long, Object>> original) {
        return new ConcurrentHashMap<>();
    }

    @WrapMethod(
        method = "getOrCreateNetworkFor(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;)Lcom/simibubi/create/content/kinetics/KineticNetwork;",
        remap = false)
    private Object prts$atomicGetOrCreateNetwork(@Coerce Object be, Operation<Object> original) {
        if (be instanceof BlockEntity blockEntity) {
            Level level = blockEntity.getLevel();
            Long id = prts$readNetworkId(be);
            if (level != null && id != null) {
                Map<Long, Object> worldMap = networks.get(level);
                if (worldMap != null) {
                    Object existing = worldMap.get(id);
                    if (existing != null) {
                        return existing;
                    }
                }
            }
        }
        synchronized (PRTS_NETWORK_CREATE_LOCK) {
            return original.call(be);
        }
    }

    @Unique
    private static Long prts$readNetworkId(Object be) {
        Field f = prts$networkField;
        if (f == null) {
            for (Class<?> c = be.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    Field found = c.getDeclaredField("network");
                    found.setAccessible(true);
                    prts$networkField = found;
                    f = found;
                    break;
                } catch (NoSuchFieldException ignored) {
                    // Walk superclass hierarchy to KineticBlockEntity.
                }
            }
        }
        if (f == null) {
            return null;
        }
        try {
            Object raw = f.get(be);
            return raw instanceof Long id ? id : null;
        } catch (IllegalAccessException ignored) {
            return null;
        }
    }
}
