/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.hyw;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Synchronizes ReturnableGround.LOCAL_PATHS WeakHashMap queried by vanilla mob PathNavigation. */
@LoadIfMod(modid = "hundred_years_war", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "ydmsama.hundred_years_war.main.entity.pathing.ReturnableGround", remap = false)
public abstract class PrtsHywReturnableGroundConcurrentMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private static Map<Path, Boolean> LOCAL_PATHS;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$syncLocalPaths(CallbackInfo ci) {
        WeakHashMap<Path, Boolean> next = new WeakHashMap<>();
        if (LOCAL_PATHS != null && !LOCAL_PATHS.isEmpty()) {
            next.putAll(LOCAL_PATHS);
        }
        LOCAL_PATHS = Collections.synchronizedMap(next);
    }
}
