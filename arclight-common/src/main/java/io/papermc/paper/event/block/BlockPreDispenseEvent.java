/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class BlockPreDispenseEvent extends org.bukkit.event.block.BlockEvent implements org.bukkit.event.Cancellable {

    public BlockPreDispenseEvent(org.bukkit.block.Block arg0, org.bukkit.inventory.ItemStack arg1, int arg2) {
        super((org.bukkit.block.Block) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getItemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getSlot() {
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
