/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.Furnace.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.Furnace.class, remap = false)
public interface PaperFurnaceApiMixin {

    public default double getCookSpeedMultiplier() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCookSpeedMultiplier(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getRecipeUsedCount(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasRecipeUsedCount(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setRecipeUsedCount(org.bukkit.inventory.CookingRecipe<?> arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setRecipesUsed(java.util.Map<org.bukkit.inventory.CookingRecipe<?>, java.lang.Integer> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
