/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.world.border;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class WorldBorderBoundsChangeEvent extends io.papermc.paper.event.world.border.WorldBorderEvent implements org.bukkit.event.Cancellable {

    public WorldBorderBoundsChangeEvent(org.bukkit.World arg0, org.bukkit.WorldBorder arg1, io.papermc.paper.event.world.border.WorldBorderBoundsChangeEvent.Type arg2, double arg3, double arg4, long arg5) {
        super((org.bukkit.World) null, (org.bukkit.WorldBorder) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.world.border.WorldBorderBoundsChangeEvent.Type getType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getOldSize() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getNewSize() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNewSize(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long getDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDuration(long arg0) {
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

    public enum Type {
        STARTED_MOVE,
        INSTANT_MOVE;

    }
}
