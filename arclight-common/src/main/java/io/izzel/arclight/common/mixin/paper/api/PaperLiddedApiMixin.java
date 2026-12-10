/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.Lidded.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.Lidded.class, remap = false)
public interface PaperLiddedApiMixin {

    public default boolean isOpen() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
