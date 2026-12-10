/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerArmorChangeEvent extends org.bukkit.event.player.PlayerEvent {

    public PlayerArmorChangeEvent(org.bukkit.entity.Player arg0, com.destroystokyo.paper.event.player.PlayerArmorChangeEvent.SlotType arg1, org.bukkit.inventory.ItemStack arg2, org.bukkit.inventory.ItemStack arg3) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.event.player.PlayerArmorChangeEvent.SlotType getSlotType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getOldItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getNewItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public enum SlotType {
        HEAD,
        CHEST,
        LEGS,
        FEET;


        public java.util.Set<org.bukkit.Material> getTypes() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public static com.destroystokyo.paper.event.player.PlayerArmorChangeEvent.SlotType getByMaterial(org.bukkit.Material arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public static boolean isEquipable(org.bukkit.Material arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
