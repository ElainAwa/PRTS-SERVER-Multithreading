/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * Bounds BalloonBuilder.upwardsBiasedFloodFill against unbounded air-pocket DoS scans (default
 * cap 4096 blocks / radius 32) and corrects the y=-1 packed-long +1 bit-carry overflow when
 * checking the block directly above the current position.
 */
@LoadIfMod(modid = "aeronautics", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.content.blocks.hot_air.balloon.graph.BalloonBuilder", remap = false)
public abstract class PrtsAeroBalloonBuilderGuardMixin {

    @Unique
    private static final int PRTS_MAX_BLOCKS = 4096;
    @Unique
    private static final int PRTS_MAX_HORIZONTAL_RADIUS = 32;
    @Unique
    private static final int PRTS_MAX_VERTICAL_SPAN = 64;

    // [0]=originX, [1]=originY, [2]=originZ, [3]=visitedCount, [4]=recursionDepth, [5]=aborted
    @Unique
    private static final ThreadLocal<int[]> PRTS_SCAN_STATE = ThreadLocal.withInitial(() -> new int[6]);

    @WrapMethod(method = "upwardsBiasedFloodFill", remap = false)
    private static boolean prts$boundFloodFill(@Coerce Object levelAccel, BlockPos startPos,
                                               @Coerce Object outGraph, @Coerce Object existingGraph,
                                               @Coerce Object blockedGraph, Operation<Boolean> original) {
        int[] state = PRTS_SCAN_STATE.get();
        if (state[4] == 0) {
            state[0] = startPos.getX();
            state[1] = startPos.getY();
            state[2] = startPos.getZ();
            state[3] = 0;
            state[5] = 0;
        }
        if (state[5] != 0
            || Math.abs(startPos.getX() - state[0]) > PRTS_MAX_HORIZONTAL_RADIUS
            || Math.abs(startPos.getZ() - state[2]) > PRTS_MAX_HORIZONTAL_RADIUS
            || Math.abs(startPos.getY() - state[1]) > PRTS_MAX_VERTICAL_SPAN
            || state[3] >= PRTS_MAX_BLOCKS) {
            state[5] = 1;
            return false;
        }
        state[4]++;
        try {
            boolean ok = original.call(levelAccel, startPos, outGraph, existingGraph, blockedGraph);
            return ok && state[5] == 0;
        } finally {
            state[4]--;
        }
    }

    @WrapOperation(
        method = "upwardsBiasedFloodFill",
        at = @At(
            value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/LongSet;contains(J)Z",
            ordinal = 0
        ),
        remap = false)
    private static boolean prts$fixAboveLongPacking(LongSet visited, long rawAboveLong,
                                                    Operation<Boolean> original,
                                                    @Local BlockPos.MutableBlockPos currentPos) {
        long safeAboveLong = BlockPos.asLong(currentPos.getX(), currentPos.getY() + 1, currentPos.getZ());
        return original.call(visited, safeAboveLong);
    }

    @WrapOperation(
        method = "upwardsBiasedFloodFill",
        at = @At(
            value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/LongArrayFIFOQueue;enqueue(J)V"
        ),
        remap = false)
    private static void prts$capFloodFillEnqueue(LongArrayFIFOQueue queue, long packedPos,
                                                 Operation<Void> original) {
        int[] state = PRTS_SCAN_STATE.get();
        if (state[4] > 0) {
            if (state[5] != 0) {
                return;
            }
            int x = BlockPos.getX(packedPos);
            int y = BlockPos.getY(packedPos);
            int z = BlockPos.getZ(packedPos);
            if (state[3] >= PRTS_MAX_BLOCKS
                || Math.abs(x - state[0]) > PRTS_MAX_HORIZONTAL_RADIUS
                || Math.abs(z - state[2]) > PRTS_MAX_HORIZONTAL_RADIUS
                || Math.abs(y - state[1]) > PRTS_MAX_VERTICAL_SPAN) {
                state[5] = 1;
                return;
            }
            state[3]++;
        }
        original.call(queue, packedPos);
    }
}
