/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import io.izzel.arclight.common.paper.PaperTypeStatics;
import org.spongepowered.asm.mixin.Mixin;

// Paper chunk key on org.bukkit.Chunk. The key uses the server's chunk position packing.
@Mixin(value = org.bukkit.Chunk.class, remap = false)
public interface PaperChunkApiMixin {

    public default long getChunkKey() {
        org.bukkit.Chunk chunk = (org.bukkit.Chunk) (Object) this;
        return PaperTypeStatics.chunkKey(chunk.getX(), chunk.getZ());
    }
}
