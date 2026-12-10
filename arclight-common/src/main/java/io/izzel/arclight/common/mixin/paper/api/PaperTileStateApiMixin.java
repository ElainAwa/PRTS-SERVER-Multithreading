/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.TileState.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.TileState.class, remap = false)
public interface PaperTileStateApiMixin {

    public default boolean isSnapshot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
