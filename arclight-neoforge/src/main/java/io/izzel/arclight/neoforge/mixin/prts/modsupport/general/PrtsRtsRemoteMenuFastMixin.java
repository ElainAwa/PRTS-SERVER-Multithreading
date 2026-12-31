/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.neoforge.prts.kernel.RtsRemoteMenuCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Replaces per-player-tick Class.forName lookups in RtsRemoteMenuCompat.isInstanceOf with a
 * lock-free ClassValue cache. */
@LoadIfMod(modid = "rtsbuilding", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.rtsbuilding.rtsbuilding.compat.remote.RtsRemoteMenuCompat", remap = false)
public abstract class PrtsRtsRemoteMenuFastMixin {

    @Inject(
        method = "isInstanceOf(Ljava/lang/Object;Ljava/lang/String;)Z",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$cachedIsInstanceOf(Object obj, String className,
                                                CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(RtsRemoteMenuCache.isInstanceOf(obj, className));
    }
}
