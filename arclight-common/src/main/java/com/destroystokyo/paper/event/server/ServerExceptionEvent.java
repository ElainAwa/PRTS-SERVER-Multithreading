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

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
