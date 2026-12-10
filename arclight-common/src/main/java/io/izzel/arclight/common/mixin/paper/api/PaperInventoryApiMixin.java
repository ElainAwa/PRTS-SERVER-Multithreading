/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.Inventory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.Inventory.class, remap = false)
public interface PaperInventoryApiMixin {

    public default java.util.HashMap<java.lang.Integer, org.bukkit.inventory.ItemStack> removeItemAnySlot(
            org.bukkit.inventory.ItemStack... arg0) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int close() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.InventoryHolder getHolder(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
