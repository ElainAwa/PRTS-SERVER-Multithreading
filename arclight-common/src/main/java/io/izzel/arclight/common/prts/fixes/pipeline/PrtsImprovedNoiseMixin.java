/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.WorldgenFastMath;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Replaces the inner permutation lookups and gradient table indirections of {@link ImprovedNoise}
 * with {@link WorldgenFastMath} when {@code chunk-parallel} is enabled. Preserves exact vanilla
 * floating-point operation order for bit-identical terrain.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ImprovedNoise.class)
public abstract class PrtsImprovedNoiseMixin {

    @Shadow
    @Final
    private byte[] p;

    @Shadow
    @Final
    public double xo;

    @Shadow
    @Final
    public double yo;

    @Shadow
    @Final
    public double zo;

    @Inject(method = "noise(DDDDD)D", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$fastNoise(
            double x,
            double y,
            double z,
            double yScale,
            double yMax,
            CallbackInfoReturnable<Double> cir) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        cir.setReturnValue(WorldgenFastMath.improvedNoise(
            this.p, this.xo, this.yo, this.zo, x, y, z, yScale, yMax));
    }

    @Inject(method = "sampleAndLerp", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$fastSampleAndLerp(
            int gridX,
            int gridY,
            int gridZ,
            double deltaX,
            double weirdDeltaY,
            double deltaZ,
            double deltaY,
            CallbackInfoReturnable<Double> cir) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        cir.setReturnValue(WorldgenFastMath.improvedNoiseSampleAndLerp(
            this.p, gridX, gridY, gridZ, deltaX, weirdDeltaY, deltaZ, deltaY));
    }
}
