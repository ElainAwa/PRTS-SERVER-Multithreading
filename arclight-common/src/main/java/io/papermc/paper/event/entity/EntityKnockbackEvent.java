/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class EntityKnockbackEvent extends org.bukkit.event.entity.EntityEvent implements org.bukkit.event.Cancellable {
    protected org.bukkit.util.Vector knockback;

    public EntityKnockbackEvent(org.bukkit.entity.Entity arg0, io.papermc.paper.event.entity.EntityKnockbackEvent.Cause arg1, org.bukkit.util.Vector arg2) {
        super((org.bukkit.entity.Entity) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.entity.EntityKnockbackEvent.Cause getCause() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.Vector getKnockback() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setKnockback(org.bukkit.util.Vector arg0) {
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
        DAMAGE,
        ENTITY_ATTACK,
        EXPLOSION,
        SHIELD_BLOCK,
        SWEEP_ATTACK,
        PUSH,
        UNKNOWN;

    }
}
