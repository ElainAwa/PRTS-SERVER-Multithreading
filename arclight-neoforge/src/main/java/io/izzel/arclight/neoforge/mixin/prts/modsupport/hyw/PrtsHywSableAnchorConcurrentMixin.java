/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.hyw;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Upgrades SableLivingEntityLoadAnchorService.ANCHOR_STATES to a lock-free weak-key concurrent map. */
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
        ANCHOR_STATES = PrtsModConcurrency.newWeakKeyNullSafeConcurrentMap(ANCHOR_STATES);
    }
}
