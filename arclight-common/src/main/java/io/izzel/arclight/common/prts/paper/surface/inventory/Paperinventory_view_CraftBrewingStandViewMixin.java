/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperBlockHelpers;
import org.bukkit.craftbukkit.v.inventory.view.CraftBrewingStandView;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftBrewingStandView.class, remap = false)
public abstract class Paperinventory_view_CraftBrewingStandViewMixin {

    private CraftBrewingStandView self() {
        return (CraftBrewingStandView) (Object) this;
    }

    public int getRecipeBrewTime() {
        return PaperBlockHelpers.BrewingStands.getRecipeBrewTime(this.self());
    }

    public void setRecipeBrewTime(int arg0) {
        PaperBlockHelpers.BrewingStands.setRecipeBrewTime(this.self(), arg0);
    }
}
