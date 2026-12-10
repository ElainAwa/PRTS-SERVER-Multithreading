/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.server;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerResourcesReloadedEvent extends org.bukkit.event.server.ServerEvent {
    public static final org.bukkit.event.HandlerList HANDLER_LIST = null;

    public ServerResourcesReloadedEvent(io.papermc.paper.event.server.ServerResourcesReloadedEvent.Cause arg0) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.server.ServerResourcesReloadedEvent.Cause getCause() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public enum Cause {
        COMMAND,
        PLUGIN;

    }
}
