/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerOpenSignEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerOpenSignEvent(org.bukkit.entity.Player arg0, org.bukkit.block.Sign arg1, org.bukkit.block.sign.Side arg2, io.papermc.paper.event.player.PlayerOpenSignEvent.Cause arg3) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Sign getSign() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.sign.Side getSide() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.player.PlayerOpenSignEvent.Cause getCause() {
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

    public enum Cause {
        PLACE,
        INTERACT,
        PLUGIN,
        UNKNOWN;

    }
}
