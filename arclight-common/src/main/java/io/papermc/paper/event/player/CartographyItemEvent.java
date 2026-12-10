/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class CartographyItemEvent extends org.bukkit.event.inventory.InventoryClickEvent {

    public CartographyItemEvent(org.bukkit.inventory.InventoryView arg0, org.bukkit.event.inventory.InventoryType.SlotType arg1, int arg2, org.bukkit.event.inventory.ClickType arg3, org.bukkit.event.inventory.InventoryAction arg4) {
        super((org.bukkit.inventory.InventoryView) null, (org.bukkit.event.inventory.InventoryType.SlotType) null, 0, (org.bukkit.event.inventory.ClickType) null, (org.bukkit.event.inventory.InventoryAction) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public CartographyItemEvent(org.bukkit.inventory.InventoryView arg0, org.bukkit.event.inventory.InventoryType.SlotType arg1, int arg2, org.bukkit.event.inventory.ClickType arg3, org.bukkit.event.inventory.InventoryAction arg4, int arg5) {
        super((org.bukkit.inventory.InventoryView) null, (org.bukkit.event.inventory.InventoryType.SlotType) null, 0, (org.bukkit.event.inventory.ClickType) null, (org.bukkit.event.inventory.InventoryAction) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.CartographyInventory getInventory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
