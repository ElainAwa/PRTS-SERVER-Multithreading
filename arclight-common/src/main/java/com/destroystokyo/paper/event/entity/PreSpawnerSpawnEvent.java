/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PreSpawnerSpawnEvent extends com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent {

    public PreSpawnerSpawnEvent(org.bukkit.Location arg0, org.bukkit.entity.EntityType arg1, org.bukkit.Location arg2) {
        super((org.bukkit.Location) null, (org.bukkit.entity.EntityType) null, (org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getSpawnerLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
