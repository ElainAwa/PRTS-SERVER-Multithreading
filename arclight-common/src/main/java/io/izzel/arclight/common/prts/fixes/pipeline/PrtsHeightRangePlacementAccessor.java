/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.world.level.levelgen.heightproviders.HeightProvider;
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Accessor for {@link HeightRangePlacement#height} to avoid single-element Stream allocation. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(HeightRangePlacement.class)
public interface PrtsHeightRangePlacementAccessor {

    @Accessor("height")
    HeightProvider prts$height();
}
