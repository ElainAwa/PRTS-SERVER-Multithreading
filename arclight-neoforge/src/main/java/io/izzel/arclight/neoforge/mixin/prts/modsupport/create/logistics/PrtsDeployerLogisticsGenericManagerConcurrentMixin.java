/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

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

/** Replaces bare static HashMaps in Deployer LogisticsGenericManager with null-key-safe concurrent
 * maps so parallel logistics panels never race on summary cache lookups or lazy registrations. */
@LoadIfMod(modid = "deployer", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "net.liukrast.deployer.lib.logistics.packagerLink.LogisticsGenericManager", remap = false)
public abstract class PrtsDeployerLogisticsGenericManagerConcurrentMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private static Map<Object, Object> ACCURATE_SUMMARIES;

    @Shadow(remap = false)
    @Mutable
    @Final
    private static Map<Object, Object> SUMMARIES;

    @Inject(method = "<clinit>()V", at = @At("TAIL"), remap = false)
    private static void prts$useConcurrentSummaryMaps(CallbackInfo ci) {
        ACCURATE_SUMMARIES = PrtsModConcurrency.newNullSafeConcurrentMap(ACCURATE_SUMMARIES);
        SUMMARIES = PrtsModConcurrency.newNullSafeConcurrentMap(SUMMARIES);
    }
}
