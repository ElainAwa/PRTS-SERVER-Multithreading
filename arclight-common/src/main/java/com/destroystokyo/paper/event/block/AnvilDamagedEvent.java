/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class AnvilDamagedEvent extends org.bukkit.event.inventory.InventoryEvent implements org.bukkit.event.Cancellable {

    public AnvilDamagedEvent(org.bukkit.inventory.InventoryView arg0, org.bukkit.block.data.BlockData arg1) {
        super((org.bukkit.inventory.InventoryView) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.AnvilInventory getInventory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.event.block.AnvilDamagedEvent.DamageState getDamageState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDamageState(com.destroystokyo.paper.event.block.AnvilDamagedEvent.DamageState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isBreaking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBreaking(boolean arg0) {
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

    public enum DamageState {
        FULL,
        CHIPPED,
        DAMAGED,
        BROKEN;


        public org.bukkit.Material getMaterial() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public static com.destroystokyo.paper.event.block.AnvilDamagedEvent.DamageState getState(org.bukkit.block.data.BlockData arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public static com.destroystokyo.paper.event.block.AnvilDamagedEvent.DamageState getState(org.bukkit.Material arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
