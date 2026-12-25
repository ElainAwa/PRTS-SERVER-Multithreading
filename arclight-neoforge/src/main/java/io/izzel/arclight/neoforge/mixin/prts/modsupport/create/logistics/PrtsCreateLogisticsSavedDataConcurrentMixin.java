/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Backs LogisticsNetworkSavedData.logisticsNetworks with ConcurrentHashMap so saved data and
 * GlobalLogisticsManager share the exact same thread-safe network table across world saves. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.LogisticsNetworkSavedData", remap = false)
public abstract class PrtsCreateLogisticsSavedDataConcurrentMixin {

    @Shadow(remap = false)
    private Map<UUID, Object> logisticsNetworks;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentSavedNetworks(CallbackInfo ci) {
        if (!(this.logisticsNetworks instanceof ConcurrentHashMap)) {
            this.logisticsNetworks = this.logisticsNetworks == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.logisticsNetworks);
        }
    }
}
