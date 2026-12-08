/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.apache.commons.lang3.mutable.MutableDouble;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Accelerates {@link Aquifer.NoiseBasedAquifer#computeSubstance} when {@code chunk-parallel} is
 * enabled by caching unpacked cell coordinates, stepping flat grid indices without per-cell
 * multiplications, resolving {@code aquiferCache} directly by tracked cell index, and reusing the
 * per-aquifer barrier scratch holder. Preserves exact vanilla tie-breaking and fluid decisions.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(Aquifer.NoiseBasedAquifer.class)
public abstract class PrtsAquiferFastMixin {

    @Shadow
    @Final
    private static double FLOWING_UPDATE_SIMULARITY;

    @Shadow
    @Final
    private PositionalRandomFactory positionalRandomFactory;

    @Shadow
    @Final
    private Aquifer.FluidStatus[] aquiferCache;

    @Shadow
    @Final
    private long[] aquiferLocationCache;

    @Shadow
    @Final
    private Aquifer.FluidPicker globalFluidPicker;

    @Shadow
    private boolean shouldScheduleFluidUpdate;

    @Shadow
    @Final
    private int minGridX;

    @Shadow
    @Final
    private int minGridY;

    @Shadow
    @Final
    private int minGridZ;

    @Shadow
    @Final
    private int gridSizeX;

    @Shadow
    @Final
    private int gridSizeZ;

    @Shadow
    private static double similarity(int firstDistance, int secondDistance) {
        throw new AssertionError();
    }

    @Shadow
    private double calculatePressure(
            DensityFunction.FunctionContext ctx,
            MutableDouble barrierNoise,
            Aquifer.FluidStatus first,
            Aquifer.FluidStatus second) {
        throw new AssertionError();
    }

    @Shadow
    private Aquifer.FluidStatus computeFluid(int x, int y, int z) {
        throw new AssertionError();
    }

    @Unique
    private int[] prts$locX;

    @Unique
    private int[] prts$locY;

    @Unique
    private int[] prts$locZ;

    @Unique
    private MutableDouble prts$barrierScratch;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void prts$initCoordinateCache(CallbackInfo ci) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        int len = this.aquiferLocationCache.length;
        this.prts$locX = new int[len];
        this.prts$locY = new int[len];
        this.prts$locZ = new int[len];
        this.prts$barrierScratch = new MutableDouble(Double.NaN);
    }

    @Unique
    private Aquifer.FluidStatus prts$statusAtIndex(int idx) {
        Aquifer.FluidStatus[] cache = this.aquiferCache;
        Aquifer.FluidStatus status = cache[idx];
        if (status != null) {
            return status;
        }
        status = this.computeFluid(this.prts$locX[idx], this.prts$locY[idx], this.prts$locZ[idx]);
        cache[idx] = status;
        return status;
    }

    @Inject(method = "computeSubstance", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$fastComputeSubstance(
            DensityFunction.FunctionContext ctx,
            double substance,
            CallbackInfoReturnable<BlockState> cir) {
        int[] locX = this.prts$locX;
        if (locX == null) {
            return;
        }
        int x = ctx.blockX();
        int y = ctx.blockY();
        int z = ctx.blockZ();
        if (substance > 0.0) {
            this.shouldScheduleFluidUpdate = false;
            cir.setReturnValue(null);
            return;
        }
        Aquifer.FluidStatus global = this.globalFluidPicker.computeFluid(x, y, z);
        if (global.at(y).is(Blocks.LAVA)) {
            this.shouldScheduleFluidUpdate = false;
            cir.setReturnValue(Blocks.LAVA.defaultBlockState());
            return;
        }
        int gx = (x - 5) >> 4;
        int gy = Math.floorDiv(y + 1, 12);
        int gz = (z - 5) >> 4;

        int dist1 = Integer.MAX_VALUE;
        int dist2 = Integer.MAX_VALUE;
        int dist3 = Integer.MAX_VALUE;
        int idx1 = 0;
        int idx2 = 0;
        int idx3 = 0;

        long[] packedCache = this.aquiferLocationCache;
        int[] locY = this.prts$locY;
        int[] locZ = this.prts$locZ;
        int strideZ = this.gridSizeX;
        int strideY = strideZ * this.gridSizeZ;
        int baseIdx = ((gy - 1 - this.minGridY) * this.gridSizeZ + (gz - this.minGridZ)) * strideZ
            + (gx - this.minGridX);

        for (int dx = 0; dx <= 1; dx++) {
            int cx = gx + dx;
            int idxX = baseIdx + dx;
            for (int dy = -1; dy <= 1; dy++) {
                int cy = gy + dy;
                int idxXY = idxX + (dy + 1) * strideY;
                for (int dz = 0; dz <= 1; dz++) {
                    int idx = idxXY + dz * strideZ;
                    int lx;
                    int ly;
                    int lz;
                    if (packedCache[idx] != Long.MAX_VALUE) {
                        lx = locX[idx];
                        ly = locY[idx];
                        lz = locZ[idx];
                    } else {
                        int cz = gz + dz;
                        RandomSource rand = this.positionalRandomFactory.at(cx, cy, cz);
                        lx = cx * 16 + rand.nextInt(10);
                        ly = cy * 12 + rand.nextInt(9);
                        lz = cz * 16 + rand.nextInt(10);
                        packedCache[idx] = BlockPos.asLong(lx, ly, lz);
                        locX[idx] = lx;
                        locY[idx] = ly;
                        locZ[idx] = lz;
                    }
                    int ox = lx - x;
                    int oy = ly - y;
                    int oz = lz - z;
                    int dist = ox * ox + oy * oy + oz * oz;
                    if (dist1 >= dist) {
                        idx3 = idx2;
                        idx2 = idx1;
                        idx1 = idx;
                        dist3 = dist2;
                        dist2 = dist1;
                        dist1 = dist;
                    } else if (dist2 >= dist) {
                        idx3 = idx2;
                        idx2 = idx;
                        dist3 = dist2;
                        dist2 = dist;
                    } else if (dist3 >= dist) {
                        idx3 = idx;
                        dist3 = dist;
                    }
                }
            }
        }

        Aquifer.FluidStatus status1 = this.prts$statusAtIndex(idx1);
        double sim12 = similarity(dist1, dist2);
        BlockState state = status1.at(y);
        if (sim12 <= 0.0) {
            this.shouldScheduleFluidUpdate = sim12 >= FLOWING_UPDATE_SIMULARITY;
            cir.setReturnValue(state);
            return;
        }
        if (state.is(Blocks.WATER) && this.globalFluidPicker.computeFluid(x, y - 1, z).at(y - 1).is(Blocks.LAVA)) {
            this.shouldScheduleFluidUpdate = true;
            cir.setReturnValue(state);
            return;
        }
        MutableDouble barrier = this.prts$barrierScratch;
        barrier.setValue(Double.NaN);
        Aquifer.FluidStatus status2 = this.prts$statusAtIndex(idx2);
        double p12 = sim12 * this.calculatePressure(ctx, barrier, status1, status2);
        if (substance + p12 > 0.0) {
            this.shouldScheduleFluidUpdate = false;
            cir.setReturnValue(null);
            return;
        }
        Aquifer.FluidStatus status3 = this.prts$statusAtIndex(idx3);
        double sim13 = similarity(dist1, dist3);
        if (sim13 > 0.0) {
            double p13 = sim12 * sim13 * this.calculatePressure(ctx, barrier, status1, status3);
            if (substance + p13 > 0.0) {
                this.shouldScheduleFluidUpdate = false;
                cir.setReturnValue(null);
                return;
            }
        }
        double sim23 = similarity(dist2, dist3);
        if (sim23 > 0.0) {
            double p23 = sim12 * sim23 * this.calculatePressure(ctx, barrier, status2, status3);
            if (substance + p23 > 0.0) {
                this.shouldScheduleFluidUpdate = false;
                cir.setReturnValue(null);
                return;
            }
        }
        this.shouldScheduleFluidUpdate = true;
        cir.setReturnValue(state);
    }
}
