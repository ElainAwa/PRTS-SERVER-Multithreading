/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.packet;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerChunkUnloadEvent extends org.bukkit.event.world.ChunkEvent {

    public PlayerChunkUnloadEvent(org.bukkit.Chunk arg0, org.bukkit.entity.Player arg1) {
        super((org.bukkit.Chunk) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Player getPlayer() {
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
