/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerHandshakeEvent extends org.bukkit.event.Event implements org.bukkit.event.Cancellable {

    public PlayerHandshakeEvent(java.lang.String arg0, boolean arg1) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public PlayerHandshakeEvent(java.lang.String arg0, java.lang.String arg1, boolean arg2) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getOriginalHandshake() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getOriginalSocketAddressHostname() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getServerHostname() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setServerHostname(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getSocketAddressHostname() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSocketAddressHostname(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.UUID getUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setUniqueId(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getPropertiesJson() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isFailed() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setFailed(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPropertiesJson(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component failMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void failMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getFailMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setFailMessage(java.lang.String arg0) {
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
