/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerElytraBoostEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerElytraBoostEvent(org.bukkit.entity.Player arg0, org.bukkit.inventory.ItemStack arg1, org.bukkit.entity.Firework arg2, org.bukkit.inventory.EquipmentSlot arg3) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getItemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Firework getFirework() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldConsume() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShouldConsume(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.EquipmentSlot getHand() {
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
