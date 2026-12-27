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

/** Synchronizes SableLivingEntityLoadAnchorService.ANCHOR_STATES accessed during LivingEntity ticks. */
@LoadIfMod(modid = "hundred_years_war", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "ydmsama.hundred_years_war.main.utils.SableLivingEntityLoadAnchorService", remap = false)
public abstract class PrtsHywSableAnchorConcurrentMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private static Map<LivingEntity, Object> ANCHOR_STATES;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$syncAnchorStates(CallbackInfo ci) {
        WeakHashMap<LivingEntity, Object> next = new WeakHashMap<>();
        if (ANCHOR_STATES != null && !ANCHOR_STATES.isEmpty()) {
            next.putAll(ANCHOR_STATES);
        }
        ANCHOR_STATES = Collections.synchronizedMap(next);
    }
}
