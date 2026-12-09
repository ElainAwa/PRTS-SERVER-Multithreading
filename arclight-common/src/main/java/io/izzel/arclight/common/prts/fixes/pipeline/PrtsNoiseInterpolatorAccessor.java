/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invoker for package-private {@link NoiseChunk.NoiseInterpolator} stepping hooks. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(NoiseChunk.NoiseInterpolator.class)
public interface PrtsNoiseInterpolatorAccessor {

    @Invoker("selectCellYZ")
    void prts$selectCellYZ(int y, int z);

    @Invoker("updateForY")
    void prts$updateForY(double delta);

    @Invoker("updateForX")
    void prts$updateForX(double delta);

    @Invoker("updateForZ")
    void prts$updateForZ(double delta);
}
