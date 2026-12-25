/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces Create's static BeltHelper.uprightCache fastutil map with a ConcurrentHashMap after
 * class initialization so parallel Funnel/Belt ticks never race on rehash or trigger demotion. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.belt.BeltHelper", remap = false)
public abstract class PrtsCreateBeltHelperCacheMixin {

    @Shadow(remap = false)
    public static Map<Object, Boolean> uprightCache;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useConcurrentUprightCache(CallbackInfo ci) {
        uprightCache = new ConcurrentHashMap<>();
    }
}
