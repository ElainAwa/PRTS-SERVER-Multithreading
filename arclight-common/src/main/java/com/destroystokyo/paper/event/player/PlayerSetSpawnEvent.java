/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerSetSpawnEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerSetSpawnEvent(org.bukkit.entity.Player arg0, com.destroystokyo.paper.event.player.PlayerSetSpawnEvent.Cause arg1, org.bukkit.Location arg2, boolean arg3, boolean arg4, net.kyori.adventure.text.Component arg5) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.event.player.PlayerSetSpawnEvent.Cause getCause() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLocation(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isForced() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setForced(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean willNotifyPlayer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNotifyPlayer(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component getNotification() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNotification(net.kyori.adventure.text.Component arg0) {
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

    public enum Cause {
        BED,
        RESPAWN_ANCHOR,
        PLAYER_RESPAWN,
        COMMAND,
        PLUGIN,
        UNKNOWN;

    }
}
