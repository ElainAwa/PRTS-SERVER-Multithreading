/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Random;

/** Replaces LogisticsManager.r with a lock-free ThreadLocalRandom proxy to eliminate shared RNG contention. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.LogisticsManager", remap = false)
public abstract class PrtsCreateLogisticsRandomMixin {

    @Shadow(remap = false)
    private static Random r;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useThreadLocalRandom(CallbackInfo ci) {
        r = PrtsModConcurrency.threadLocalRandomProxy();
    }
}
