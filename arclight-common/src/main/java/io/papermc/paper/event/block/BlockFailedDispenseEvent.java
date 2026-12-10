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

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
