/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.world.border;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class WorldBorderCenterChangeEvent extends io.papermc.paper.event.world.border.WorldBorderEvent implements org.bukkit.event.Cancellable {

    public WorldBorderCenterChangeEvent(org.bukkit.World arg0, org.bukkit.WorldBorder arg1, org.bukkit.Location arg2, org.bukkit.Location arg3) {
        super((org.bukkit.World) null, (org.bukkit.WorldBorder) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getOldCenter() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getNewCenter() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNewCenter(org.bukkit.Location arg0) {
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
