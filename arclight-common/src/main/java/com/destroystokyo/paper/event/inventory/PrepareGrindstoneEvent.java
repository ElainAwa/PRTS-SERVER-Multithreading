/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.inventory;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PrepareGrindstoneEvent extends com.destroystokyo.paper.event.inventory.PrepareResultEvent {

    public PrepareGrindstoneEvent(org.bukkit.inventory.InventoryView arg0, org.bukkit.inventory.ItemStack arg1) {
        super((org.bukkit.inventory.InventoryView) null, (org.bukkit.inventory.ItemStack) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.GrindstoneInventory getInventory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
