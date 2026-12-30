/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Throttles BalloonMap.tick's unconditional every-tick markDirty call when no balloons changed. */
@LoadIfMod(modid = "aeronautics", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.content.blocks.hot_air.balloon.map.BalloonMap", remap = false)
public abstract class PrtsAeroBalloonMapDirtyThrottleMixin {

    @Shadow(remap = false)
    @Final
    private ObjectSet<?> balloons;

    @Unique
    private int prts$lastBalloonCount = -1;

    @Unique
    private int prts$ticksSinceDirty;

    @WrapOperation(
        method = "tick()V",
        at = @At(
            value = "INVOKE",
            target = "Ldev/eriksonn/aeronautics/content/blocks/hot_air/balloon/map/BalloonMap;markDirty()V"
        ),
        remap = false)
    private void prts$throttleUnchangedBalloonDirty(@Coerce Object self, Operation<Void> original) {
        int count = this.balloons != null ? this.balloons.size() : 0;
        if (count == 0 && this.prts$lastBalloonCount == 0) {
            return;
        }
        if (count != this.prts$lastBalloonCount || ++this.prts$ticksSinceDirty >= 20) {
            this.prts$lastBalloonCount = count;
            this.prts$ticksSinceDirty = 0;
            original.call(self);
        }
    }
}
