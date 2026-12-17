/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.function.Function;
import java.util.function.Supplier;

/** Reuses a single memoizing biome supplier in {@code SurfaceRules.Context#updateY} instead of
 * allocating a fresh lambda and Guava memoizing wrapper for every surface Y cell. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$Context")
public abstract class PrtsSurfaceRulesFastMixin {

    @Shadow
    @Final
    private Function<BlockPos, Holder<Biome>> biomeGetter;

    @Shadow
    long lastUpdateY;

    @Shadow
    @Final
    BlockPos.MutableBlockPos pos;

    @Shadow
    Supplier<Holder<Biome>> biome;

    @Shadow
    int blockY;

    @Shadow
    int waterHeight;

    @Shadow
    int stoneDepthBelow;

    @Shadow
    int stoneDepthAbove;

    @Unique
    private int prts$biomeX;

    @Unique
    private int prts$biomeY;

    @Unique
    private int prts$biomeZ;

    @Unique
    private Holder<Biome> prts$cachedBiome;

    @Unique
    private final Supplier<Holder<Biome>> prts$reusableBiome = () -> {
        Holder<Biome> cached = this.prts$cachedBiome;
        if (cached == null) {
            cached = this.biomeGetter.apply(this.pos.set(this.prts$biomeX, this.prts$biomeY, this.prts$biomeZ));
            this.prts$cachedBiome = cached;
        }
        return cached;
    };

    /**
     * @author PRTS
     * @reason Eliminate per-block Suppliers.memoize and lambda allocations in SurfaceRules.Context.updateY.
     *     Kept public so mods widening updateY via AccessTransformer (e.g. Structurize) do not suffer IllegalAccessError.
     */
    @Overwrite
    public void updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight,
                        int blockX, int blockY, int blockZ) {
        this.lastUpdateY++;
        this.prts$biomeX = blockX;
        this.prts$biomeY = blockY;
        this.prts$biomeZ = blockZ;
        this.prts$cachedBiome = null;
        this.biome = this.prts$reusableBiome;
        this.blockY = blockY;
        this.waterHeight = waterHeight;
        this.stoneDepthBelow = stoneDepthBelow;
        this.stoneDepthAbove = stoneDepthAbove;
    }
}
