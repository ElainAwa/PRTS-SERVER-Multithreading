/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class EntityKnockbackByEntityEvent extends io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent {

    public EntityKnockbackByEntityEvent(org.bukkit.entity.LivingEntity arg0, org.bukkit.entity.Entity arg1, io.papermc.paper.event.entity.EntityKnockbackEvent.Cause arg2, float arg3, org.bukkit.util.Vector arg4) {
        super((org.bukkit.entity.Entity) null, (io.papermc.paper.event.entity.EntityKnockbackEvent.Cause) null, (org.bukkit.entity.Entity) null, (org.bukkit.util.Vector) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.LivingEntity getEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getKnockbackStrength() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity getHitBy() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
