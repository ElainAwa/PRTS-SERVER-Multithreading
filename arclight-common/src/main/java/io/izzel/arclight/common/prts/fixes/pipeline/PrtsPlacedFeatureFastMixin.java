/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.HeightRangePlacement;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.NoiseBasedCountPlacement;
import net.minecraft.world.level.levelgen.placement.NoiseThresholdCountPlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import org.apache.commons.lang3.mutable.MutableBoolean;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.List;
import java.util.stream.Stream;

/**
 * Replaces the nested {@link Stream#flatMap} pipeline inside {@link PlacedFeature#placeWithContext}
 * with an equivalent depth-first recursive evaluator when {@code chunk-parallel} is enabled.
 * Fast-paths {@link PlacementFilter} and standard count/spread/height modifiers without allocating
 * intermediate {@link Stream} objects while preserving exact depth-first RNG and placement order.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(PlacedFeature.class)
public abstract class PrtsPlacedFeatureFastMixin {

    @Shadow
    @Final
    private Holder<ConfiguredFeature<?, ?>> feature;

    @Shadow
    @Final
    private List<PlacementModifier> placement;

    /**
     * @author PRTS
     * @reason Eliminate multi-stage java.util.stream.flatMap allocation overhead during feature decoration.
     */
    @Overwrite
    private boolean placeWithContext(PlacementContext context, RandomSource random, BlockPos origin) {
        if (!KernelSettings.chunkParallelFast()) {
            Stream<BlockPos> stream = Stream.of(origin);
            for (PlacementModifier modifier : this.placement) {
                stream = stream.flatMap(pos -> modifier.getPositions(context, random, pos));
            }
            ConfiguredFeature<?, ?> configured = this.feature.value();
            MutableBoolean placed = new MutableBoolean();
            stream.forEach(pos -> {
                if (configured.place(context.getLevel(), context.generator(), random, pos)) {
                    placed.setTrue();
                }
            });
            return placed.isTrue();
        }
        return this.prts$evalModifier(this.placement, 0, context, random, origin, this.feature.value());
    }

    @Unique
    private boolean prts$evalModifier(
            List<PlacementModifier> modifiers,
            int idx,
            PlacementContext context,
            RandomSource random,
            BlockPos pos,
            ConfiguredFeature<?, ?> configured) {
        while (idx < modifiers.size()) {
            PlacementModifier mod = modifiers.get(idx);
            idx++;
            if (mod instanceof PlacementFilter filter) {
                if (!((PrtsPlacementFilterAccessor) filter).prts$shouldPlace(context, random, pos)) {
                    return false;
                }
                continue;
            }
            Class<?> cls = mod.getClass();
            if (cls == InSquarePlacement.class) {
                int x = random.nextInt(16) + pos.getX();
                int z = random.nextInt(16) + pos.getZ();
                pos = new BlockPos(x, pos.getY(), z);
                continue;
            }
            if (cls == HeightmapPlacement.class) {
                int x = pos.getX();
                int z = pos.getZ();
                int y = context.getHeight(((PrtsHeightmapPlacementAccessor) mod).prts$heightmap(), x, z);
                if (y <= context.getMinBuildHeight()) {
                    return false;
                }
                pos = new BlockPos(x, y, z);
                continue;
            }
            if (cls == HeightRangePlacement.class) {
                pos = pos.atY(((PrtsHeightRangePlacementAccessor) mod).prts$height().sample(random, context));
                continue;
            }
            if (cls == CountPlacement.class
                || cls == NoiseBasedCountPlacement.class
                || cls == NoiseThresholdCountPlacement.class) {
                int count = ((PrtsRepeatingPlacementAccessor) mod).prts$count(random, pos);
                if (count <= 0) {
                    return false;
                }
                if (count == 1) {
                    continue;
                }
                boolean any = false;
                for (int i = 0; i < count; i++) {
                    if (this.prts$evalModifier(modifiers, idx, context, random, pos, configured)) {
                        any = true;
                    }
                }
                return any;
            }
            int nextIdx = idx;
            boolean[] any = new boolean[1];
            mod.getPositions(context, random, pos).forEach(nextPos -> {
                if (this.prts$evalModifier(modifiers, nextIdx, context, random, nextPos, configured)) {
                    any[0] = true;
                }
            });
            return any[0];
        }
        return configured.place(context.getLevel(), context.generator(), random, pos);
    }
}
