/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ThrownEggHatchEvent extends org.bukkit.event.Event {

    public ThrownEggHatchEvent(org.bukkit.entity.Egg arg0, boolean arg1, byte arg2, org.bukkit.entity.EntityType arg3) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Egg getEgg() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isHatching() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHatching(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.EntityType getHatchingType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHatchingType(org.bukkit.entity.EntityType arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public byte getNumHatches() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNumHatches(byte arg0) {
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
