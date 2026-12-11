/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.BrewingStand.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.BrewingStand.class, remap = false)
public interface PaperBrewingStandApiMixin {

    public default void setRecipeBrewTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getRecipeBrewTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
