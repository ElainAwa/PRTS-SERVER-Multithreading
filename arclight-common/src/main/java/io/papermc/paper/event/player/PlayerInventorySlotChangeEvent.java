/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerInventorySlotChangeEvent extends org.bukkit.event.player.PlayerEvent {

    public PlayerInventorySlotChangeEvent(org.bukkit.entity.Player arg0, int arg1, org.bukkit.inventory.ItemStack arg2, org.bukkit.inventory.ItemStack arg3) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getRawSlot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getSlot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getOldItemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getNewItemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldTriggerAdvancements() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShouldTriggerAdvancements(boolean arg0) {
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
