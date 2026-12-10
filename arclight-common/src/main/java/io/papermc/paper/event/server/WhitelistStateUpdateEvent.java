/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.server;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class WhitelistStateUpdateEvent extends org.bukkit.event.Event implements org.bukkit.event.Cancellable {

    public WhitelistStateUpdateEvent(com.destroystokyo.paper.profile.PlayerProfile arg0, io.papermc.paper.event.server.WhitelistStateUpdateEvent.WhitelistStatus arg1) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.OfflinePlayer getPlayer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.profile.PlayerProfile getPlayerProfile() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.server.WhitelistStateUpdateEvent.WhitelistStatus getStatus() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();

    public org.bukkit.event.HandlerList getHandlers() {
        return HANDLERS;
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        return HANDLERS;
    }

    public enum WhitelistStatus {
        ADDED,
        REMOVED;

    }
}
