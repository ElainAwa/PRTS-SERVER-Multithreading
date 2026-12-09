/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.WorldgenFastMath;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Caches {@link PerlinNoise} octave amplitudes in a flat primitive {@code double[]} array and
 * evaluates {@link #getValue(double, double, double, double, double, boolean)} with inline
 * bit-identical coordinate wrapping to eliminate per-octave {@link DoubleList} dispatch.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(PerlinNoise.class)
public abstract class PrtsPerlinNoiseFastMixin {

    @Shadow
    @Final
    private ImprovedNoise[] noiseLevels;

    @Shadow
    @Final
    private DoubleList amplitudes;

    @Shadow
    @Final
    private double lowestFreqValueFactor;

    @Shadow
    @Final
    private double lowestFreqInputFactor;

    @Unique
    private double[] prts$amplitudes;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void prts$cacheAmplitudes(CallbackInfo ci) {
        this.prts$amplitudes = this.amplitudes.toDoubleArray();
    }

    /**
     * @author PRTS
     * @reason Eliminate per-octave DoubleList interface dispatch and inline Perlin coordinate wrap.
     */
    @Overwrite
    public double getValue(double x, double y, double z, double yScale, double yMax, boolean useOrigin) {
        double total = 0.0;
        double inputFactor = this.lowestFreqInputFactor;
        double valueFactor = this.lowestFreqValueFactor;
        ImprovedNoise[] levels = this.noiseLevels;
        double[] amps = this.prts$amplitudes;
        for (int i = 0; i < levels.length; i++) {
            ImprovedNoise noise = levels[i];
            if (noise != null) {
                double sample = noise.noise(
                    WorldgenFastMath.perlinWrap(x * inputFactor),
                    useOrigin ? -noise.yo : WorldgenFastMath.perlinWrap(y * inputFactor),
                    WorldgenFastMath.perlinWrap(z * inputFactor),
                    yScale * inputFactor,
                    yMax * inputFactor);
                total += amps[i] * sample * valueFactor;
            }
            inputFactor *= 2.0;
            valueFactor /= 2.0;
        }
        return total;
    }
}
