/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerItemFrameChangeEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerItemFrameChangeEvent(org.bukkit.entity.Player arg0, org.bukkit.entity.ItemFrame arg1, org.bukkit.inventory.ItemStack arg2, io.papermc.paper.event.player.PlayerItemFrameChangeEvent.ItemFrameChangeAction arg3) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.ItemFrame getItemFrame() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getItemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setItemStack(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.player.PlayerItemFrameChangeEvent.ItemFrameChangeAction getAction() {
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

    public enum ItemFrameChangeAction {
        PLACE,
        REMOVE,
        ROTATE;

    }
}
