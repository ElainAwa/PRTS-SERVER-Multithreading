/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerConnectionCloseEvent extends org.bukkit.event.Event {

    public PlayerConnectionCloseEvent(java.util.UUID arg0, java.lang.String arg1, java.net.InetAddress arg2, boolean arg3) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.UUID getPlayerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getPlayerName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.net.InetAddress getIpAddress() {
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
