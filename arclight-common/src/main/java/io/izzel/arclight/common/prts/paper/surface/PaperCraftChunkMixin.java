/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.CraftChunk.class, remap = false)
public abstract class PaperCraftChunkMixin {

    public org.bukkit.ChunkSnapshot getChunkSnapshot(boolean arg0, boolean arg1, boolean arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection getTileEntities(java.util.function.Predicate arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.BlockState[] getTileEntities(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
