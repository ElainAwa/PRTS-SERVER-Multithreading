/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;

/**
 * Flattens {@link Beardifier} structure piece and junction iterators into primitive arrays at
 * construction time so {@link Beardifier#compute} avoids per-block iterator rewinding and returns
 * immediately for chunks without nearby structure pieces. Uses priority 500 so mod {@code RETURN}
 * injections still execute on the fast exit path.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(value = Beardifier.class, priority = 500)
public abstract class PrtsBeardifierMixin {

    @Unique
    private static final int[] EMPTY_INTS = new int[0];

    @Unique
    private static final TerrainAdjustment[] EMPTY_ADJ = new TerrainAdjustment[0];

    @Shadow
    @Final
    private ObjectListIterator<Beardifier.Rigid> pieceIterator;

    @Shadow
    @Final
    private ObjectListIterator<JigsawJunction> junctionIterator;

    @Shadow
    private static double getBuryContribution(double dx, double dy, double dz) {
        throw new AssertionError();
    }

    @Shadow
    private static double getBeardContribution(int dx, int dy, int dz, int groundY) {
        throw new AssertionError();
    }

    @Unique
    private int[] prts$rigidBounds;

    @Unique
    private TerrainAdjustment[] prts$rigidAdj;

    @Unique
    private int prts$rigidCount;

    @Unique
    private int[] prts$junctionCoords;

    @Unique
    private int prts$junctionCount;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void prts$flattenIterators(
            ObjectListIterator<Beardifier.Rigid> pieces,
            ObjectListIterator<JigsawJunction> junctions,
            CallbackInfo ci) {
        if (!this.pieceIterator.hasNext()) {
            this.prts$rigidBounds = EMPTY_INTS;
            this.prts$rigidAdj = EMPTY_ADJ;
            this.prts$rigidCount = 0;
        } else {
            ArrayList<Beardifier.Rigid> list = new ArrayList<>();
            while (this.pieceIterator.hasNext()) {
                list.add(this.pieceIterator.next());
            }
            this.pieceIterator.back(Integer.MAX_VALUE);
            int count = list.size();
            int[] bounds = new int[count * 7];
            TerrainAdjustment[] adj = new TerrainAdjustment[count];
            for (int i = 0; i < count; i++) {
                Beardifier.Rigid rigid = list.get(i);
                BoundingBox box = rigid.box();
                int base = i * 7;
                bounds[base] = box.minX();
                bounds[base + 1] = box.maxX();
                bounds[base + 2] = box.minY();
                bounds[base + 3] = box.maxY();
                bounds[base + 4] = box.minZ();
                bounds[base + 5] = box.maxZ();
                bounds[base + 6] = box.minY() + rigid.groundLevelDelta();
                adj[i] = rigid.terrainAdjustment();
            }
            this.prts$rigidBounds = bounds;
            this.prts$rigidAdj = adj;
            this.prts$rigidCount = count;
        }

        if (!this.junctionIterator.hasNext()) {
            this.prts$junctionCoords = EMPTY_INTS;
            this.prts$junctionCount = 0;
        } else {
            ArrayList<JigsawJunction> list = new ArrayList<>();
            while (this.junctionIterator.hasNext()) {
                list.add(this.junctionIterator.next());
            }
            this.junctionIterator.back(Integer.MAX_VALUE);
            int count = list.size();
            int[] coords = new int[count * 3];
            for (int i = 0; i < count; i++) {
                JigsawJunction j = list.get(i);
                int base = i * 3;
                coords[base] = j.getSourceX();
                coords[base + 1] = j.getSourceGroundY();
                coords[base + 2] = j.getSourceZ();
            }
            this.prts$junctionCoords = coords;
            this.prts$junctionCount = count;
        }
    }

    @Inject(method = "compute", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$fastCompute(DensityFunction.FunctionContext ctx, CallbackInfoReturnable<Double> cir) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        int[] bounds = this.prts$rigidBounds;
        if (bounds == null) {
            return;
        }
        int rigidCount = this.prts$rigidCount;
        int junctionCount = this.prts$junctionCount;
        if (rigidCount == 0 && junctionCount == 0) {
            cir.setReturnValue(0.0);
            return;
        }
        int x = ctx.blockX();
        int y = ctx.blockY();
        int z = ctx.blockZ();
        double sum = 0.0;
        TerrainAdjustment[] adjustments = this.prts$rigidAdj;
        for (int i = 0; i < rigidCount; i++) {
            int base = i * 7;
            int dx = Math.max(0, Math.max(bounds[base] - x, x - bounds[base + 1]));
            int dz = Math.max(0, Math.max(bounds[base + 4] - z, z - bounds[base + 5]));
            int groundY = bounds[base + 6];
            int dyGround = y - groundY;
            TerrainAdjustment adj = adjustments[i];
            int dy = switch (adj) {
                case NONE -> 0;
                case BURY, BEARD_THIN -> dyGround;
                case BEARD_BOX -> Math.max(0, Math.max(groundY - y, y - bounds[base + 3]));
                case ENCAPSULATE -> Math.max(0, Math.max(bounds[base + 2] - y, y - bounds[base + 3]));
            };
            sum += switch (adj) {
                case NONE -> 0.0;
                case BURY -> getBuryContribution(dx, (double) dy / 2.0, dz);
                case BEARD_THIN, BEARD_BOX -> getBeardContribution(dx, dy, dz, dyGround) * 0.8;
                case ENCAPSULATE -> getBuryContribution((double) dx / 2.0, (double) dy / 2.0, (double) dz / 2.0) * 0.8;
            };
        }
        int[] junctions = this.prts$junctionCoords;
        for (int i = 0; i < junctionCount; i++) {
            int base = i * 3;
            int dx = x - junctions[base];
            int dy = y - junctions[base + 1];
            int dz = z - junctions[base + 2];
            sum += getBeardContribution(dx, dy, dz, dy) * 0.4;
        }
        cir.setReturnValue(sum);
    }
}
