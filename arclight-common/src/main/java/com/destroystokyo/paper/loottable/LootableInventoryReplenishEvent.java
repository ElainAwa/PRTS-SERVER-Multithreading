/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.loottable;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class LootableInventoryReplenishEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public LootableInventoryReplenishEvent(org.bukkit.entity.Player arg0, com.destroystokyo.paper.loottable.LootableInventory arg1) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.loottable.LootableInventory getInventory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
