/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.hyw;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Synchronizes CombatAlertCoordinator.STATES WeakHashMap accessed from LivingEntity hurt hooks. */
@LoadIfMod(modid = "hundred_years_war", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "ydmsama.hundred_years_war.main.entity.utils.CombatAlertCoordinator", remap = false)
public abstract class PrtsHywCombatAlertConcurrentMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private static Map<LivingEntity, Object> STATES;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$syncCombatAlertStates(CallbackInfo ci) {
        WeakHashMap<LivingEntity, Object> next = new WeakHashMap<>();
        if (STATES != null && !STATES.isEmpty()) {
            next.putAll(STATES);
        }
        STATES = Collections.synchronizedMap(next);
    }
}
