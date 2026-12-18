/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftFurnace.class, remap = false)
public abstract class Paperblock_CraftFurnaceMixin {

    public double getCookSpeedMultiplier() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getRecipeUsedCount(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasRecipeUsedCount(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCookSpeedMultiplier(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRecipeUsedCount(org.bukkit.inventory.CookingRecipe arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRecipesUsed(java.util.Map arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
