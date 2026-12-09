/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Own a block write's section right at the real LevelChunk mutation. The enclosing Level.setBlock
 * frame already holds the section and owns any declared claim, so this frame nests on the same
 * token, never re-judges a claim, and only adds the section right when a writer reaches LevelChunk
 * directly. Whether the write landed is read from the real setter's own result: a previous state is
 * returned only for a reference replacement, and the requested state is read back as the witness. */
package io.izzel.arclight.common.prts.fixes;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;

@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(LevelChunk.class)
public abstract class PrtsLevelChunkMutationMixin {

    @WrapMethod(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;")
    private BlockState prts$ownChunkMutation(BlockPos pos, BlockState state, boolean isMoving,
                                             Operation<BlockState> original) {
        if (!PrtsWorldWriteTaps.installed()) {
            return original.call(pos, state, isMoving);
        }
        LevelChunk chunk = (LevelChunk) (Object) this;
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        // The original resolves this same section first; reading it here keeps an invalid-Y result.
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        Level level = chunk.getLevel();
        PrtsWorldWriteTaps.Decision decision = PrtsWorldWriteTaps.beginSectionMutation(level, x, y, z);
        boolean judged = decision.judge();
        if (judged) {
            String worldId = level.dimension().location().toString();
            if (!decision.admitLazy(level, worldId, () -> null)) {
                decision.abort(level);
                return null;
            }
        }
        try {
            BlockState previous = original.call(pos, state, isMoving);
            if (judged) {
                BlockState current = section.getBlockState(x & 15, y & 15, z & 15);
                // The setter returns a previous reference only when it replaced a different state;
                // the current cell must be the requested one. Both together are the mutation witness.
                boolean applied = previous != null && previous != state && current == state;
                decision.complete(level, x, y, z, current, applied);
            }
            return previous;
        } catch (Throwable thrown) {
            try {
                decision.abort(level);
            } catch (Throwable cleanup) {
                thrown.addSuppressed(cleanup);
            }
            throw thrown;
        }
    }
}
