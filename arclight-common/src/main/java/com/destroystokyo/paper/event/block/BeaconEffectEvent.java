/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class BeaconEffectEvent extends org.bukkit.event.block.BlockEvent implements org.bukkit.event.Cancellable {

    public BeaconEffectEvent(org.bukkit.block.Block arg0, org.bukkit.potion.PotionEffect arg1, org.bukkit.entity.Player arg2, boolean arg3) {
        super((org.bukkit.block.Block) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffect getEffect() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setEffect(org.bukkit.potion.PotionEffect arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Player getPlayer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isPrimary() {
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
