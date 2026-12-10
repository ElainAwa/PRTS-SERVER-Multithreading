/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.TNTPrimed.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.TNTPrimed.class, remap = false)
public interface PaperTNTPrimedApiMixin {

    public default org.bukkit.Location getSourceLoc() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBlockData(org.bukkit.block.data.BlockData arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.data.BlockData getBlockData() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
