/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.mojang.datafixers.util.Either;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Caches the resolved {@link Climate.ParameterList} returned by {@link MultiNoiseBiomeSource#parameters}
 * using a lock-free release/acquire pair keyed by {@code this.parameters} identity. Eliminates
 * repeated {@link Either#map} evaluation and any mod wrapper monitor contention on hot parallel
 * biome sampling while automatically invalidating if a mod replaces {@code parameters}.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(value = MultiNoiseBiomeSource.class, priority = 1500)
public abstract class PrtsMultiNoiseBiomeSourceMixin {

    @Shadow
    @Final
    private Either<Climate.ParameterList<Holder<Biome>>, Holder<MultiNoiseBiomeSourceParameterList>> parameters;

    @Unique
    private Climate.ParameterList<Holder<Biome>> prts$cachedParams;

    @Unique
    private volatile Object prts$cachedSource;

    @Inject(method = "parameters", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$fastCachedParameters(
            CallbackInfoReturnable<Climate.ParameterList<Holder<Biome>>> cir) {
        Object source = this.prts$cachedSource;
        if (source != null && source == this.parameters) {
            Climate.ParameterList<Holder<Biome>> cached = this.prts$cachedParams;
            if (cached != null) {
                cir.setReturnValue(cached);
            }
        }
    }

    @Inject(method = "parameters", at = @At("RETURN"), require = 1)
    private void prts$cacheResolvedParameters(
            CallbackInfoReturnable<Climate.ParameterList<Holder<Biome>>> cir) {
        Object source = this.parameters;
        if (this.prts$cachedSource != source && KernelSettings.chunkParallelFast()) {
            Climate.ParameterList<Holder<Biome>> resolved = cir.getReturnValue();
            if (resolved != null) {
                this.prts$cachedParams = resolved;
                this.prts$cachedSource = source;
            }
        }
    }
}
