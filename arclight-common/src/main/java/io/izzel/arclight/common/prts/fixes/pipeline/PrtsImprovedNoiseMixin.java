/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.WorldgenFastMath;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

/** Delegates {@link ImprovedNoise} to bit-identical {@link WorldgenFastMath} kernels without boxing. */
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

    /** @author PRTS @reason Avoid CallbackInfoReturnable allocation and Double boxing on hot noise path. */
    @Overwrite
    public double noise(double x, double y, double z, double yScale, double yMax) {
        return WorldgenFastMath.improvedNoise(
            this.p, this.xo, this.yo, this.zo, x, y, z, yScale, yMax);
    }

    /** @author PRTS @reason Avoid CallbackInfoReturnable allocation and Double boxing on hot noise path. */
    @Overwrite
    private double sampleAndLerp(
            int gridX,
            int gridY,
            int gridZ,
            double deltaX,
            double weirdDeltaY,
            double deltaZ,
            double deltaY) {
        return WorldgenFastMath.improvedNoiseSampleAndLerp(
            this.p, gridX, gridY, gridZ, deltaX, weirdDeltaY, deltaZ, deltaY);
    }
}
