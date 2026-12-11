/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerLoomPatternSelectEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerLoomPatternSelectEvent(org.bukkit.entity.Player arg0, org.bukkit.inventory.LoomInventory arg1, org.bukkit.block.banner.PatternType arg2) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.LoomInventory getLoomInventory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.banner.PatternType getPatternType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPatternType(org.bukkit.block.banner.PatternType arg0) {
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
