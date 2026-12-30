/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/** Upgrades ServerHandleHoldingHandler.holdingPlayers to a copy-on-write concurrent map. */
@LoadIfMod(modid = "simulated", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.handle.ServerHandleHoldingHandler", remap = false)
public abstract class PrtsSimulatedHandleConcurrentMixin {

    @Shadow(remap = false)
    public static Object2IntMap<UUID> holdingPlayers;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$makeHoldingPlayersConcurrent(CallbackInfo ci) {
        holdingPlayers = PrtsModConcurrency.newCopyOnWriteObject2IntMap(holdingPlayers);
    }
}
