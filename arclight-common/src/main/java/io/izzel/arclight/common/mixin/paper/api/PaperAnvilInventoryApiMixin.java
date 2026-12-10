/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.AnvilInventory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.AnvilInventory.class, remap = false)
public interface PaperAnvilInventoryApiMixin {

    public default org.bukkit.inventory.ItemStack getFirstItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setFirstItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getSecondItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSecondItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getResult() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResult(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
