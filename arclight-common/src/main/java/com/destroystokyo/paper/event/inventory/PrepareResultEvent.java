/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.inventory;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PrepareResultEvent extends org.bukkit.event.inventory.PrepareInventoryResultEvent {

    public PrepareResultEvent(org.bukkit.inventory.InventoryView arg0, org.bukkit.inventory.ItemStack arg1) {
        super((org.bukkit.inventory.InventoryView) null, (org.bukkit.inventory.ItemStack) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getResult() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setResult(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
