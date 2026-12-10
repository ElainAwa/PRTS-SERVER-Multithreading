/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerItemCooldownEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerItemCooldownEvent(org.bukkit.entity.Player arg0, org.bukkit.Material arg1, int arg2) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Material getType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCooldown(int arg0) {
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
