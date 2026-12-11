/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class EntityPushedByEntityAttackEvent extends io.papermc.paper.event.entity.EntityKnockbackEvent implements org.bukkit.event.Cancellable {

    public EntityPushedByEntityAttackEvent(org.bukkit.entity.Entity arg0, io.papermc.paper.event.entity.EntityKnockbackEvent.Cause arg1, org.bukkit.entity.Entity arg2, org.bukkit.util.Vector arg3) {
        super((org.bukkit.entity.Entity) null, (io.papermc.paper.event.entity.EntityKnockbackEvent.Cause) null, (org.bukkit.util.Vector) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity getPushedBy() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.Vector getAcceleration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setAcceleration(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
