/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class CompostItemEvent extends org.bukkit.event.block.BlockEvent {

    public CompostItemEvent(org.bukkit.block.Block arg0, org.bukkit.inventory.ItemStack arg1, boolean arg2) {
        super((org.bukkit.block.Block) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean willRaiseLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWillRaiseLevel(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
