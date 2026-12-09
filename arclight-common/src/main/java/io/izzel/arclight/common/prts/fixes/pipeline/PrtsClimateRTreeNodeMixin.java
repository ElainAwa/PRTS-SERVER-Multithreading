/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.WorldgenFastMath;
import net.minecraft.world.level.biome.Climate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Flat {@code long[14]} 7D bounds cache for {@code Climate.RTree.Node#distance(long[])}. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(targets = "net.minecraft.world.level.biome.Climate$RTree$Node")
public abstract class PrtsClimateRTreeNodeMixin {

    @Shadow
    @Final
    protected Climate.Parameter[] parameterSpace;

    @Unique
    private long[] prts$flatBounds;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void prts$flattenBounds(List<Climate.Parameter> space, CallbackInfo ci) {
        Climate.Parameter[] params = this.parameterSpace;
        if (params != null && params.length == 7) {
            long[] flat = new long[14];
            for (int i = 0; i < 7; i++) {
                flat[i * 2] = params[i].min();
                flat[i * 2 + 1] = params[i].max();
            }
            this.prts$flatBounds = flat;
        }
    }

    /** @author PRTS @reason Direct primitive distance without CallbackInfoReturnable or Long boxing. */
    @Overwrite
    public long distance(long[] values) {
        long[] bounds = this.prts$flatBounds;
        if (bounds != null) {
            return WorldgenFastMath.climateDistance7(bounds, values);
        }
        long sum = 0L;
        for (int i = 0; i < 7; i++) {
            long d = this.parameterSpace[i].distance(values[i]);
            sum += d * d;
        }
        return sum;
    }
}
