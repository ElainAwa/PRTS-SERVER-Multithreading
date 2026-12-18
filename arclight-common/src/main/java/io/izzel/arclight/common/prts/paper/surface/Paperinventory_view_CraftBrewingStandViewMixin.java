/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.view.CraftBrewingStandView.class, remap = false)
public abstract class Paperinventory_view_CraftBrewingStandViewMixin {

    public int getRecipeBrewTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRecipeBrewTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
