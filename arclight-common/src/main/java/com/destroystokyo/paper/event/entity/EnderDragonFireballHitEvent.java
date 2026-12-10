/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class EnderDragonFireballHitEvent extends org.bukkit.event.entity.EntityEvent implements org.bukkit.event.Cancellable {

    public EnderDragonFireballHitEvent(org.bukkit.entity.DragonFireball arg0, java.util.Collection<org.bukkit.entity.LivingEntity> arg1, org.bukkit.entity.AreaEffectCloud arg2) {
        super((org.bukkit.entity.Entity) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.DragonFireball getEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getTargets() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.AreaEffectCloud getAreaEffectCloud() {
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
