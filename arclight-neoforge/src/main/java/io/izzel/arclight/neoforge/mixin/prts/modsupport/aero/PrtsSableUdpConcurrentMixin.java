/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Upgrades SableUDPServer.udpAuthStates to a weak-key concurrent map. */
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.network.udp.SableUDPServer", remap = false)
public abstract class PrtsSableUdpConcurrentMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private Map<Connection, Object> udpAuthStates;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$makeUdpAuthStatesConcurrent(CallbackInfo ci) {
        this.udpAuthStates = PrtsModConcurrency.newWeakKeyNullSafeConcurrentMap(this.udpAuthStates);
    }
}
