/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Random;

/** Replaces TransportedItemStack.R with a lock-free ThreadLocalRandom proxy to prevent CAS contention on belts. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack", remap = false)
public abstract class PrtsCreateTransportedItemRandomMixin {

    @Shadow(remap = false)
    private static Random R;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useThreadLocalRandom(CallbackInfo ci) {
        R = PrtsModConcurrency.threadLocalRandomProxy();
    }
}
