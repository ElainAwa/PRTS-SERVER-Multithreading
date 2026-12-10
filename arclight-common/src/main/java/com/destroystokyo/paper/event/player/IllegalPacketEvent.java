/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class IllegalPacketEvent extends org.bukkit.event.player.PlayerEvent {

    public IllegalPacketEvent(org.bukkit.entity.Player arg0, java.lang.String arg1, java.lang.String arg2, java.lang.Exception arg3) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isShouldKick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShouldKick(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getKickMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setKickMessage(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getExceptionMessage() {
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
