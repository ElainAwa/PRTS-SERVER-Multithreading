/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.WorldgenFastMath;
import net.minecraft.util.CubicSpline;
import net.minecraft.util.Mth;
import net.minecraft.util.ToFloatFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Flat child array and primitive binary search for {@link CubicSpline.Multipoint}. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(CubicSpline.Multipoint.class)
public abstract class PrtsCubicSplineFastMixin<C, I extends ToFloatFunction<C>> {

    @Shadow
    @Final
    private I coordinate;

    @Shadow
    @Final
    float[] locations;

    @Shadow
    @Final
    private List<CubicSpline<C, I>> values;

    @Shadow
    @Final
    private float[] derivatives;

    @Shadow
    private static float linearExtend(float coord, float[] locations, float value, float[] derivatives, int index) {
        throw new AssertionError();
    }

    @Unique
    private CubicSpline<C, I>[] prts$valuesArray;

    @SuppressWarnings("unchecked")
    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void prts$cacheValuesArray(CallbackInfo ci) {
        this.prts$valuesArray = this.values.toArray(new CubicSpline[0]);
    }

    /** @author PRTS @reason Primitive binary search without IntPredicate lambda capture. */
    @Overwrite
    private static int findIntervalStart(float[] locations, float value) {
        return WorldgenFastMath.splineIntervalStart(locations, value);
    }

    /** @author PRTS @reason Flat array lookup and inline binary search on terrain shaper splines. */
    @Overwrite
    public float apply(C ctx) {
        float coord = this.coordinate.apply(ctx);
        float[] locs = this.locations;
        int idx = WorldgenFastMath.splineIntervalStart(locs, coord);
        int last = locs.length - 1;
        CubicSpline<C, I>[] vals = this.prts$valuesArray;
        float[] derivs = this.derivatives;
        if (idx < 0) {
            return linearExtend(coord, locs, vals[0].apply(ctx), derivs, 0);
        }
        if (idx == last) {
            return linearExtend(coord, locs, vals[last].apply(ctx), derivs, last);
        }
        float x0 = locs[idx];
        float x1 = locs[idx + 1];
        float t = (coord - x0) / (x1 - x0);
        float v0 = vals[idx].apply(ctx);
        float v1 = vals[idx + 1].apply(ctx);
        float a = derivs[idx] * (x1 - x0) - (v1 - v0);
        float b = -derivs[idx + 1] * (x1 - x0) + (v1 - v0);
        return Mth.lerp(t, v0, v1) + t * (1.0F - t) * Mth.lerp(t, a, b);
    }
}
