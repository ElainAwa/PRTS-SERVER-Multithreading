/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerLecternPageChangeEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerLecternPageChangeEvent(org.bukkit.entity.Player arg0, org.bukkit.block.Lectern arg1, org.bukkit.inventory.ItemStack arg2, io.papermc.paper.event.player.PlayerLecternPageChangeEvent.PageChangeDirection arg3, int arg4, int arg5) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Lectern getLectern() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getBook() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.player.PlayerLecternPageChangeEvent.PageChangeDirection getPageChangeDirection() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getOldPage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getNewPage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNewPage(int arg0) {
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

    public enum PageChangeDirection {
        LEFT,
        RIGHT;

    }
}
