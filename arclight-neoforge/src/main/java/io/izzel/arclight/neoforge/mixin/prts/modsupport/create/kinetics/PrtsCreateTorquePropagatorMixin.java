/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces TorquePropagator's world and per-world network maps with ConcurrentHashMap and turns
 * cold network insertion into atomic putIfAbsent so parallel kinetic workers never overwrite a
 * freshly registered KineticNetwork and drop generator capacity. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.TorquePropagator", remap = false)
public abstract class PrtsCreateTorquePropagatorMixin {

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

    @WrapOperation(
        method = "getOrCreateNetworkFor(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;)Lcom/simibubi/create/content/kinetics/KineticNetwork;",
        at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"),
        remap = false)
    private Object prts$putIfAbsentNetwork(Map<Object, Object> instance, Object key, Object value,
                                           Operation<Object> original) {
        return instance.putIfAbsent(key, value);
    }
}
