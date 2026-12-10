/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.profile;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PreFillProfileEvent extends org.bukkit.event.Event {

    public PreFillProfileEvent(com.destroystokyo.paper.profile.PlayerProfile arg0) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.profile.PlayerProfile getPlayerProfile() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setProperties(java.util.Collection<com.destroystokyo.paper.profile.ProfileProperty> arg0) {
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
