/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.block.BrewingStartEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.block.BrewingStartEvent.class, remap = false)
public abstract class PaperBrewingStartEventApiMixin {

    public int getRecipeBrewTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRecipeBrewTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getBrewingTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBrewingTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
