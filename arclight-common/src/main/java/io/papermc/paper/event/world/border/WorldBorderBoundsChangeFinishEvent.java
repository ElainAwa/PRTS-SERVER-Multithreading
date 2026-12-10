/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.world.border;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class WorldBorderBoundsChangeFinishEvent extends io.papermc.paper.event.world.border.WorldBorderEvent {

    public WorldBorderBoundsChangeFinishEvent(org.bukkit.World arg0, org.bukkit.WorldBorder arg1, double arg2, double arg3, double arg4) {
        super((org.bukkit.World) null, (org.bukkit.WorldBorder) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getOldSize() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getNewSize() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getDuration() {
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
