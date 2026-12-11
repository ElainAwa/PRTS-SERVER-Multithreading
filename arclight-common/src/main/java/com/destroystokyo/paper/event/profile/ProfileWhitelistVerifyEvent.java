/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.profile;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ProfileWhitelistVerifyEvent extends org.bukkit.event.Event {

    public ProfileWhitelistVerifyEvent(com.destroystokyo.paper.profile.PlayerProfile arg0, boolean arg1, boolean arg2, boolean arg3, java.lang.String arg4) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ProfileWhitelistVerifyEvent(com.destroystokyo.paper.profile.PlayerProfile arg0, boolean arg1, boolean arg2, boolean arg3, net.kyori.adventure.text.Component arg4) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getKickMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setKickMessage(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component kickMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void kickMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.profile.PlayerProfile getPlayerProfile() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isWhitelisted() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWhitelisted(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isOp() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isWhitelistEnabled() {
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
