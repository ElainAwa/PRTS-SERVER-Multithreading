/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.SmithingInventory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.SmithingInventory.class, remap = false)
public interface PaperSmithingInventoryApiMixin {

    public default org.bukkit.inventory.ItemStack getInputTemplate() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setInputTemplate(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getInputEquipment() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setInputEquipment(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getInputMineral() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setInputMineral(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
