/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerPickItemEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerPickItemEvent(org.bukkit.entity.Player arg0, int arg1, int arg2) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getTargetSlot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTargetSlot(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getSourceSlot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSourceSlot(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
