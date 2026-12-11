/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class EntityMoveEvent extends org.bukkit.event.entity.EntityEvent implements org.bukkit.event.Cancellable {

    public EntityMoveEvent(org.bukkit.entity.LivingEntity arg0, org.bukkit.Location arg1, org.bukkit.Location arg2) {
        super((org.bukkit.entity.Entity) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.LivingEntity getEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getFrom() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setFrom(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getTo() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTo(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasChangedPosition() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasExplicitlyChangedPosition() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasChangedBlock() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasExplicitlyChangedBlock() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasChangedOrientation() {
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
