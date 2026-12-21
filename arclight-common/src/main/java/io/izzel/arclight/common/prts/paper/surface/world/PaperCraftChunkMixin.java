/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.world;

import io.izzel.arclight.common.prts.papersupport.PaperChunks;
import org.bukkit.craftbukkit.v.CraftChunk;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftChunk.class, remap = false)
public abstract class PaperCraftChunkMixin {

    public org.bukkit.ChunkSnapshot getChunkSnapshot(boolean arg0, boolean arg1, boolean arg2, boolean arg3) {
        return PaperChunks.snapshot((CraftChunk) (Object) this, arg0, arg1, arg2, arg3);
    }

    public java.util.Collection getTileEntities(java.util.function.Predicate arg0, boolean arg1) {
        return PaperChunks.tileEntities((CraftChunk) (Object) this, arg0, arg1);
    }

    public org.bukkit.block.BlockState[] getTileEntities(boolean arg0) {
        return PaperChunks.tileEntities((CraftChunk) (Object) this, arg0);
    }
}
