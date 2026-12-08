/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Accessor for {@link HeightmapPlacement#heightmap} to avoid single-element Stream allocation. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(HeightmapPlacement.class)
public interface PrtsHeightmapPlacementAccessor {

    @Accessor("heightmap")
    Heightmap.Types prts$heightmap();
}
