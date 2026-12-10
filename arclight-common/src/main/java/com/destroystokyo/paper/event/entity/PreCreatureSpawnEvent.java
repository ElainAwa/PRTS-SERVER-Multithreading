/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PreCreatureSpawnEvent extends org.bukkit.event.Event implements org.bukkit.event.Cancellable {

    public PreCreatureSpawnEvent(org.bukkit.Location arg0, org.bukkit.entity.EntityType arg1, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg2) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getSpawnLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.EntityType getType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldAbortSpawn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShouldAbortSpawn(boolean arg0) {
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
