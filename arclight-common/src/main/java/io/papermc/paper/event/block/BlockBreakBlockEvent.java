/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class BlockBreakBlockEvent extends org.bukkit.event.block.BlockExpEvent {

    public BlockBreakBlockEvent(org.bukkit.block.Block arg0, org.bukkit.block.Block arg1, java.util.List<org.bukkit.inventory.ItemStack> arg2) {
        super((org.bukkit.block.Block) null, 0);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<org.bukkit.inventory.ItemStack> getDrops() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Block getSource() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();

    public org.bukkit.event.HandlerList getHandlers() {
        return HANDLERS;
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        return HANDLERS;
    }
}
