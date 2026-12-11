/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.CartographyInventory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.CartographyInventory.class, remap = false)
public interface PaperCartographyInventoryApiMixin {

    public default org.bukkit.inventory.ItemStack getResult() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setResult(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
