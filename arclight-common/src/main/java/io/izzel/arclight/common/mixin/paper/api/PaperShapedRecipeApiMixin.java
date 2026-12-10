/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.ShapedRecipe.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.ShapedRecipe.class, remap = false)
public abstract class PaperShapedRecipeApiMixin {

    public org.bukkit.inventory.ShapedRecipe setIngredient(char arg0, org.bukkit.inventory.ItemStack arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
