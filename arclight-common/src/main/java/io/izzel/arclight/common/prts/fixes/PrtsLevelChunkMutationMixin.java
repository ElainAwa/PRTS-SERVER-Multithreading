/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Own a block write's section right at the real LevelChunk mutation. The enclosing Level.setBlock
 * frame already holds the section and owns any declared claim, so this frame nests on the same
 * token, never re-judges a claim, and only adds the section right when a writer reaches LevelChunk
 * directly. Whether the write landed is read from the real setter's own result: a previous state is
 * returned only for a reference replacement, and the requested state is read back as the witness. */
package io.izzel.arclight.common.prts.fixes;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(LevelChunk.class)
public abstract class PrtsLevelChunkMutationMixin {

    @WrapOperation(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"),
        require = 1)
    private BlockState prts$ownChunkMutation(LevelChunkSection section, int localX, int localY, int localZ,
                                             BlockState state, Operation<BlockState> original,
                                             @Local(argsOnly = true) BlockPos pos) {
        if (!PrtsWorldWriteTaps.installed()) {
            return original.call(section, localX, localY, localZ, state);
        }
        LevelChunk chunk = (LevelChunk) (Object) this;
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        Level level = chunk.getLevel();
        PrtsWorldWriteTaps.Decision decision = PrtsWorldWriteTaps.beginSectionMutation(level, x, y, z);
        boolean judged = decision.judge();
        if (judged) {
            String worldId = level.dimension().location().toString();
            if (!decision.admitLazy(level, worldId, () -> null)) {
                decision.abort(level);
                return state;
            }
        }
        try {
            BlockState previous = original.call(section, localX, localY, localZ, state);
            if (judged) {
                BlockState current = section.getBlockState(localX, localY, localZ);
                // Confirm the section replacement immediately before onRemove/onPlace callbacks run
                // so nested block updates in the same section see the updated revision.
                boolean applied = previous != null && previous != state && current == state;
                decision.complete(level, x, y, z, current, applied);
            }
            return previous;
        } catch (Throwable thrown) {
            try {
                decision.abort(level, thrown);
            } catch (Throwable cleanup) {
                thrown.addSuppressed(cleanup);
            }
            throw thrown;
        }
    }

    @Inject(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("RETURN"),
        require = 1)
    private void prts$bumpDirtyRevisionOnBlockChange(BlockPos pos, BlockState state, boolean isMoving,
                                                     CallbackInfoReturnable<BlockState> cir) {
        if (cir.getReturnValue() != null) {
            ((SaveParallelRuntime.DirtyRevision) this).prts$markDirtyRevision();
        }
    }
}
