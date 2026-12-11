/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.LecternInventory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.LecternInventory.class, remap = false)
public interface PaperLecternInventoryApiMixin {

    public default org.bukkit.inventory.ItemStack getBook() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBook(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
