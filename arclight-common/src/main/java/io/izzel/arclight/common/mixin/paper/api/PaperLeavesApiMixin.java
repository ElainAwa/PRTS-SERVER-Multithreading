/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.data.type.Leaves.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.data.type.Leaves.class, remap = false)
public interface PaperLeavesApiMixin {

    public default int getMaximumDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getMinimumDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
