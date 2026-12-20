/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.minecolonies;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.PrtsMineColoniesHubAdapter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Delegates MineColonies' {@code ColonyManager.onWorldTick} to {@link PrtsMineColoniesHubAdapter}
 * so multiple colonies in one dimension execute concurrently when {@code mod-parallel} is active. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.ColonyManager", remap = false)
public abstract class PrtsMineColoniesColonyTickMixin {

    @Inject(method = "onWorldTick", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$dispatchColoniesInParallel(@Coerce Object event, CallbackInfo ci) {
        if (PrtsMineColoniesHubAdapter.tryDispatchColonies(this, event)) {
            ci.cancel();
        }
    }
}
