/* SPDX-License-Identifier: GPL-3.0-or-later */
/* The real level write entry: setBlock is wrapped so an acquired section right is released in a
 * finally (normal return reports a landing, a throw retains it as unknown effect), and each call
 * owns its own decision handle so a nested write never consumes its caller's frame. */
package io.izzel.arclight.common.prts.fixes;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsDeferredWrites;
import io.izzel.arclight.common.prts.support.PrtsStructureGrowCapture;
import io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(Level.class)
public abstract class PrtsLevelStructureGrowCaptureMixin {

    @WrapMethod(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z")
    private boolean prts$ownWorldWrite(BlockPos pos, BlockState state, int flags, int recursionLeft,
                                       Operation<Boolean> original) {
        Level level = (Level) (Object) this;
        PrtsWorldWriteTaps.Decision decision = PrtsWorldWriteTaps.beginBlockWrite(level,
            pos.getX(), pos.getY(), pos.getZ());
        boolean judged = decision.judge();
        if (judged) {
            String worldId = level.dimension().location().toString();
            if (!decision.admitLazy(level, worldId,
                () -> new PrtsDeferredWrites.LevelWrite(level, pos, state, flags, recursionLeft))) {
                // Refused before the first effect: not written, and not deferred as a success.
                decision.abort(level);
                return false;
            }
        }
        try {
            if (PrtsStructureGrowCapture.capture(level, pos, state, flags)) {
                // The generator is told the block is there; it is written only if the event allows
                // it, so the staged block is never a landing.
                decision.complete(level, pos.getX(), pos.getY(), pos.getZ(), null, false);
                return true;
            }
            boolean result = original.call(pos, state, flags, recursionLeft);
            if (judged) {
                BlockState read = level.getBlockState(pos);
                // A capture read back equal to the requested state proves only the capture; the real
                // world changed only when the call returned true and the read-back is the new state.
                boolean applied = result && read == state;
                decision.complete(level, pos.getX(), pos.getY(), pos.getZ(), read, applied);
            }
            return result;
        } catch (Throwable thrown) {
            try {
                decision.abort(level, thrown);
            } catch (Throwable cleanup) {
                thrown.addSuppressed(cleanup);
            }
            throw thrown;
        }
    }

    /** @author PRTS
     * @reason Check tree-grow overrides without CallbackInfoReturnable allocation on worker reads. */
    @Overwrite
    public BlockState getBlockState(BlockPos pos) {
        Level self = (Level) (Object) this;
        BlockState captured = PrtsStructureGrowCapture.capturedState(self, pos);
        if (captured != null) {
            return captured;
        }
        if (self.isOutsideBuildHeight(pos)) {
            return Blocks.VOID_AIR.defaultBlockState();
        }
        LevelChunk chunk = self.getChunk(SectionPos.blockToSectionCoord(pos.getX()),
            SectionPos.blockToSectionCoord(pos.getZ()));
        return chunk.getBlockState(pos);
    }
}
