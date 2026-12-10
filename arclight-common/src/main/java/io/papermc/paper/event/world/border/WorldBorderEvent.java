/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.world.border;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public abstract class WorldBorderEvent extends org.bukkit.event.world.WorldEvent {
    protected final org.bukkit.WorldBorder worldBorder = null;

    protected WorldBorderEvent(org.bukkit.World arg0, org.bukkit.WorldBorder arg1) {
        super((org.bukkit.World) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.WorldBorder getWorldBorder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
