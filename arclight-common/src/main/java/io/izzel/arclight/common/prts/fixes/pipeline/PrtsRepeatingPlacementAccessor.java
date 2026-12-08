/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.RepeatingPlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invoker for {@link RepeatingPlacement#count} to avoid per-feature IntStream allocation. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(RepeatingPlacement.class)
public interface PrtsRepeatingPlacementAccessor {

    @Invoker("count")
    int prts$count(RandomSource random, BlockPos pos);
}
