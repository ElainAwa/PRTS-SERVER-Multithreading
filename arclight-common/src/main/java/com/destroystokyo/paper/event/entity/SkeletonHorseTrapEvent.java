/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class SkeletonHorseTrapEvent extends org.bukkit.event.entity.EntityEvent implements org.bukkit.event.Cancellable {

    public SkeletonHorseTrapEvent(org.bukkit.entity.SkeletonHorse arg0) {
        super((org.bukkit.entity.Entity) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public SkeletonHorseTrapEvent(org.bukkit.entity.SkeletonHorse arg0, java.util.List<org.bukkit.entity.HumanEntity> arg1) {
        super((org.bukkit.entity.Entity) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.SkeletonHorse getEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<org.bukkit.entity.HumanEntity> getEligibleHumans() {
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
}
