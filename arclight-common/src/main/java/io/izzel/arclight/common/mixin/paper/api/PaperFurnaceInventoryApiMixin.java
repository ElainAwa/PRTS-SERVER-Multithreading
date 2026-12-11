/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.FurnaceInventory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.FurnaceInventory.class, remap = false)
public interface PaperFurnaceInventoryApiMixin {

    public default boolean isFuel(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean canSmelt(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
