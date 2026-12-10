/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.SculkCatalyst.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.SculkCatalyst.class, remap = false)
public interface PaperSculkCatalystApiMixin {

    public default void bloom(io.papermc.paper.math.Position arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
