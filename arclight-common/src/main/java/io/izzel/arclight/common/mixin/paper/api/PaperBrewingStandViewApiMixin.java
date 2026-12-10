/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.view.BrewingStandView.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.view.BrewingStandView.class, remap = false)
public interface PaperBrewingStandViewApiMixin {

    public default void setRecipeBrewTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getRecipeBrewTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
