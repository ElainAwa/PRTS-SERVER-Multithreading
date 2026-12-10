/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.server;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerExceptionEvent extends org.bukkit.event.Event {

    public ServerExceptionEvent(com.destroystokyo.paper.exception.ServerException arg0) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.exception.ServerException getException() {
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
