/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import io.izzel.arclight.common.paper.PaperTypeStatics;
import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Chunk.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Chunk.class, remap = false)
public interface PaperChunkApiMixin {

    public default long getChunkKey() {
        org.bukkit.Chunk chunk = (org.bukkit.Chunk) (Object) this;
        return PaperTypeStatics.chunkKey(chunk.getX(), chunk.getZ());
    }

    public default org.bukkit.ChunkSnapshot getChunkSnapshot(boolean arg0, boolean arg1, boolean arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.BlockState[] getTileEntities(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.block.BlockState> getTileEntities(
            java.util.function.Predicate<? super org.bukkit.block.Block> arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
