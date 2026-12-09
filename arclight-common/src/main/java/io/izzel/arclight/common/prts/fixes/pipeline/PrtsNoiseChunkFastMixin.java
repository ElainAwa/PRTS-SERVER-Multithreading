/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.server.level.ColumnPos;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseSettings;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.List;

/** Eliminates per-cell lambda/iterator allocations in {@link NoiseChunk} stepping methods and
 * per-step {@link DensityFunction.SinglePointContext} allocations in preliminary surface search. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(NoiseChunk.class)
public abstract class PrtsNoiseChunkFastMixin implements DensityFunction.ContextProvider {

    @Shadow
    @Final
    private NoiseSettings noiseSettings;

    @Shadow
    @Final
    int cellNoiseMinY;

    @Shadow
    @Final
    private int firstCellZ;

    @Shadow
    @Final
    List<NoiseChunk.NoiseInterpolator> interpolators;

    @Shadow
    @Final
    List<?> cellCaches;

    @Shadow
    @Final
    private DensityFunction initialDensityNoJaggedness;

    @Shadow
    @Final
    int cellWidth;

    @Shadow
    @Final
    int cellHeight;

    @Shadow
    boolean fillingCell;

    @Shadow
    private int cellStartBlockX;

    @Shadow
    int cellStartBlockY;

    @Shadow
    private int cellStartBlockZ;

    @Shadow
    int inCellX;

    @Shadow
    int inCellY;

    @Shadow
    int inCellZ;

    @Shadow
    long interpolationCounter;

    @Shadow
    long arrayInterpolationCounter;

    @Unique
    private final io.izzel.arclight.common.prts.kernel.domain.chunk.stage.WorldgenFastMath.MutablePointContext
        prts$prelimContext =
            new io.izzel.arclight.common.prts.kernel.domain.chunk.stage.WorldgenFastMath.MutablePointContext();

    /** @author PRTS @reason Eliminate per-step SinglePointContext allocation in preliminary surface search. */
    @Overwrite
    private int computePreliminarySurfaceLevel(long packedChunkPos) {
        int x = ColumnPos.getX(packedChunkPos);
        int z = ColumnPos.getZ(packedChunkPos);
        int minY = this.noiseSettings.minY();
        int step = this.cellHeight;
        io.izzel.arclight.common.prts.kernel.domain.chunk.stage.WorldgenFastMath.MutablePointContext ctx =
            this.prts$prelimContext;
        ctx.x = x;
        ctx.z = z;
        DensityFunction density = this.initialDensityNoJaggedness;
        for (int y = minY + this.noiseSettings.height(); y >= minY; y -= step) {
            ctx.y = y;
            if (density.compute(ctx) > 0.390625D) {
                return y;
            }
        }
        return Integer.MAX_VALUE;
    }

    /** @author PRTS @reason Eliminate per-cell Consumer lambda and iterator allocations in selectCellYZ. */
    @Overwrite
    public void selectCellYZ(int y, int z) {
        List<NoiseChunk.NoiseInterpolator> interps = this.interpolators;
        for (int i = 0, n = interps.size(); i < n; i++) {
            ((PrtsNoiseInterpolatorAccessor) (Object) interps.get(i)).prts$selectCellYZ(y, z);
        }
        this.fillingCell = true;
        this.cellStartBlockY = (y + this.cellNoiseMinY) * this.cellHeight;
        this.cellStartBlockZ = (this.firstCellZ + z) * this.cellWidth;
        this.arrayInterpolationCounter++;
        List<?> caches = this.cellCaches;
        for (int i = 0, n = caches.size(); i < n; i++) {
            PrtsCacheAllInCellAccessor cache = (PrtsCacheAllInCellAccessor) caches.get(i);
            cache.prts$noiseFiller().fillArray(cache.prts$values(), this);
        }
        this.arrayInterpolationCounter++;
        this.fillingCell = false;
    }

    /** @author PRTS @reason Eliminate per-Y Consumer lambda allocation in updateForY. */
    @Overwrite
    public void updateForY(int blockY, double delta) {
        this.inCellY = blockY - this.cellStartBlockY;
        List<NoiseChunk.NoiseInterpolator> interps = this.interpolators;
        for (int i = 0, n = interps.size(); i < n; i++) {
            ((PrtsNoiseInterpolatorAccessor) (Object) interps.get(i)).prts$updateForY(delta);
        }
    }

    /** @author PRTS @reason Eliminate per-X Consumer lambda allocation in updateForX. */
    @Overwrite
    public void updateForX(int blockX, double delta) {
        this.inCellX = blockX - this.cellStartBlockX;
        List<NoiseChunk.NoiseInterpolator> interps = this.interpolators;
        for (int i = 0, n = interps.size(); i < n; i++) {
            ((PrtsNoiseInterpolatorAccessor) (Object) interps.get(i)).prts$updateForX(delta);
        }
    }

    /** @author PRTS @reason Eliminate per-Z Consumer lambda allocation in updateForZ. */
    @Overwrite
    public void updateForZ(int blockZ, double delta) {
        this.inCellZ = blockZ - this.cellStartBlockZ;
        this.interpolationCounter++;
        List<NoiseChunk.NoiseInterpolator> interps = this.interpolators;
        for (int i = 0, n = interps.size(); i < n; i++) {
            ((PrtsNoiseInterpolatorAccessor) (Object) interps.get(i)).prts$updateForZ(delta);
        }
    }
}
