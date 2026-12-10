/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.GrindstoneInventory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.GrindstoneInventory.class, remap = false)
public interface PaperGrindstoneInventoryApiMixin {

    public default org.bukkit.inventory.ItemStack getUpperItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setUpperItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getLowerItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLowerItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getResult() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResult(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
