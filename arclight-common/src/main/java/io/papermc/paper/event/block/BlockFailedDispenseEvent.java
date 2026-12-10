/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class BlockFailedDispenseEvent extends org.bukkit.event.block.BlockEvent {

    public BlockFailedDispenseEvent(org.bukkit.block.Block arg0) {
        super((org.bukkit.block.Block) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldPlayEffect() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void shouldPlayEffect(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean callEvent() {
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
