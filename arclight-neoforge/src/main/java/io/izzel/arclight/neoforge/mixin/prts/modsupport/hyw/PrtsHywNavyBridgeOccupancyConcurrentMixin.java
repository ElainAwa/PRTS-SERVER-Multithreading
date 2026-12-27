/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.hyw;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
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

/** Upgrades NavyBridgeOccupancy.KNOWN so level-2 and level-3 nested maps are automatically thread-safe. */
@LoadIfMod(modid = "hundred_years_war", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "ydmsama.hundred_years_war.main.entity.entities.navy.collision.NavyBridgeOccupancy", remap = false)
public abstract class PrtsHywNavyBridgeOccupancyConcurrentMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private static Map<Object, Map<UUID, Map<UUID, Object>>> KNOWN;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$upgradeKnownNestedMaps(CallbackInfo ci) {
        KNOWN = PrtsModConcurrency.newWeakKeyDoubleNestedConcurrentMap(KNOWN);
    }
}
