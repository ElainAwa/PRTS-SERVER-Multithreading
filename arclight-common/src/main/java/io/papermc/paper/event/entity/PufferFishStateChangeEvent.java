/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PufferFishStateChangeEvent extends org.bukkit.event.entity.EntityEvent implements org.bukkit.event.Cancellable {

    public PufferFishStateChangeEvent(org.bukkit.entity.PufferFish arg0, int arg1) {
        super((org.bukkit.entity.Entity) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.PufferFish getEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getNewPuffState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInflating() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isDeflating() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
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
