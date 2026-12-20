/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.create;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces Create's outer and per-world {@code TorquePropagator.networks} HashMaps with
 * {@link ConcurrentHashMap}s so independent kinetic islands can register and look up their own
 * {@code KineticNetwork} instances concurrently during L1.5 topology waves. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.TorquePropagator", remap = false)
public abstract class PrtsCreateTorquePropagatorMixin {

    @Shadow
    static Map<LevelAccessor, Map<Long, Object>> networks;

    @Inject(method = "<clinit>", at = @At("TAIL"), remap = false)
    private static void prts$useConcurrentOuterMap(CallbackInfo ci) {
        networks = new ConcurrentHashMap<>();
    }

    @Inject(method = "onLoadWorld", at = @At("TAIL"), remap = false)
    private void prts$useConcurrentWorldMap(LevelAccessor world, CallbackInfo ci) {
        if (world != null) {
            networks.put(world, new ConcurrentHashMap<>());
        }
    }

    @Inject(method = "getOrCreateNetworkFor", at = @At("HEAD"), remap = false)
    private void prts$ensureConcurrentWorldMap(@Coerce Object be, CallbackInfoReturnable<?> cir) {
        if (be instanceof BlockEntity blockEntity) {
            Level level = blockEntity.getLevel();
            if (level != null) {
                networks.computeIfAbsent(level, ignored -> new ConcurrentHashMap<>());
            }
        }
    }
}
