/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.WorldgenFastMath;
import net.minecraft.world.level.biome.Climate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Caches the 7-axis {@link Climate.Parameter} bounds of each biome R-tree node in a flat
 * {@code long[14]} array so {@code Climate.RTree.Node#distance(long[])} computes exact squared
 * distances without chasing seven parameter objects per tree node.
 */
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

    @Inject(method = "distance", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$fastDistance(long[] values, CallbackInfoReturnable<Long> cir) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        long[] bounds = this.prts$flatBounds;
        if (bounds == null) {
            return;
        }
        cir.setReturnValue(WorldgenFastMath.climateDistance7(bounds, values));
    }
}
