/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.profile;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PreLookupProfileEvent extends org.bukkit.event.Event {

    public PreLookupProfileEvent(java.lang.String arg0) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.UUID getUUID() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setUUID(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<com.destroystokyo.paper.profile.ProfileProperty> getProfileProperties() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setProfileProperties(java.util.Set<com.destroystokyo.paper.profile.ProfileProperty> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void addProfileProperties(java.util.Set<com.destroystokyo.paper.profile.ProfileProperty> arg0) {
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
