/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PhantomPreSpawnEvent extends com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent {

    public PhantomPreSpawnEvent(org.bukkit.Location arg0, org.bukkit.entity.Entity arg1, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg2) {
        super((org.bukkit.Location) null, (org.bukkit.entity.EntityType) null, (org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity getSpawningEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
