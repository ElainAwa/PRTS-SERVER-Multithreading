/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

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

import java.util.Random;

/** Replaces ColonyConstants.rand with a lock-free ThreadLocalRandom proxy across parallel citizen ticks. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.api.util.constant.ColonyConstants", remap = false)
public abstract class PrtsMineColoniesConstantsRandomMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    public static Random rand;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useThreadLocalRandom(CallbackInfo ci) {
        rand = PrtsModConcurrency.threadLocalRandomProxy();
    }
}
