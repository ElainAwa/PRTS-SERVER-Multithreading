/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.hyw;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Upgrades MarchFollowConstraint static lease maps queried from PathNavigation to ConcurrentHashMap. */
@LoadIfMod(modid = "hundred_years_war", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "ydmsama.hundred_years_war.main.entity.pathing.MarchFollowConstraint", remap = false)
public abstract class PrtsHywMarchFollowConcurrentMixin {

    @Shadow(remap = false) @Mutable @Final private static Map<UUID, Object> BY_QUEUE;
    @Shadow(remap = false) @Mutable @Final private static Map<UUID, Object> BY_TARGET;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useConcurrentLeaseMaps(CallbackInfo ci) {
        if (!(BY_QUEUE instanceof ConcurrentHashMap)) {
            BY_QUEUE = BY_QUEUE == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(BY_QUEUE);
        }
        if (!(BY_TARGET instanceof ConcurrentHashMap)) {
            BY_TARGET = BY_TARGET == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(BY_TARGET);
        }
    }
}
