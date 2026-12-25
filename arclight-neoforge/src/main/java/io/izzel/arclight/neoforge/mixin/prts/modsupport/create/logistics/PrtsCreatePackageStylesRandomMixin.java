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

import java.util.Random;

/** Replaces PackageStyles.STYLE_PICKER with a lock-free ThreadLocalRandom proxy for parallel packagers. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.box.PackageStyles", remap = false)
public abstract class PrtsCreatePackageStylesRandomMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private static Random STYLE_PICKER;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useThreadLocalRandom(CallbackInfo ci) {
        STYLE_PICKER = PrtsModConcurrency.threadLocalRandomProxy();
    }
}
