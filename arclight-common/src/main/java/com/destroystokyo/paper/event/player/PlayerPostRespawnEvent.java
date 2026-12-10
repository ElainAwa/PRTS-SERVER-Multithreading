/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerPostRespawnEvent extends org.bukkit.event.player.PlayerEvent {

    public PlayerPostRespawnEvent(org.bukkit.entity.Player arg0, org.bukkit.Location arg1, boolean arg2) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getRespawnedLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isBedSpawn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
