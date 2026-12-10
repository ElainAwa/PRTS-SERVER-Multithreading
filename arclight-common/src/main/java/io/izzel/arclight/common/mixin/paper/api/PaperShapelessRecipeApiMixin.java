/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.ShapelessRecipe.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.ShapelessRecipe.class, remap = false)
public abstract class PaperShapelessRecipeApiMixin {

    public org.bukkit.inventory.ShapelessRecipe addIngredient(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ShapelessRecipe addIngredient(int arg0, org.bukkit.inventory.ItemStack arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ShapelessRecipe removeIngredient(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ShapelessRecipe removeIngredient(int arg0, org.bukkit.inventory.ItemStack arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
