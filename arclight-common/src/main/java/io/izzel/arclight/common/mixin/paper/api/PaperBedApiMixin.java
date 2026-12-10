/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.Bed.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.Bed.class, remap = false)
public interface PaperBedApiMixin {

    public default org.bukkit.DyeColor getColor() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setColor(org.bukkit.DyeColor arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
