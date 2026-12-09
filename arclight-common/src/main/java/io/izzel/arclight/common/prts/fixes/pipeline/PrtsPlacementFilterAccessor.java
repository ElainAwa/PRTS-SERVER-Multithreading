/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invoker for {@link PlacementFilter#shouldPlace} to avoid per-position Stream allocation. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(PlacementFilter.class)
public interface PrtsPlacementFilterAccessor {

    @Invoker("shouldPlace")
    boolean prts$shouldPlace(PlacementContext context, RandomSource random, BlockPos pos);
}
