/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class TNTPrimeEvent extends org.bukkit.event.block.BlockEvent implements org.bukkit.event.Cancellable {

    public TNTPrimeEvent(org.bukkit.block.Block arg0, com.destroystokyo.paper.event.block.TNTPrimeEvent.PrimeReason arg1, org.bukkit.entity.Entity arg2) {
        super((org.bukkit.block.Block) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.event.block.TNTPrimeEvent.PrimeReason getReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity getPrimerEntity() {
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

    public enum PrimeReason {
        EXPLOSION,
        FIRE,
        ITEM,
        PROJECTILE,
        REDSTONE;

    }
}
