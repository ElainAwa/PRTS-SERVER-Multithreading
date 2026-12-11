/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerUseUnknownEntityEvent extends org.bukkit.event.player.PlayerEvent {

    public PlayerUseUnknownEntityEvent(org.bukkit.entity.Player arg0, int arg1, boolean arg2, org.bukkit.inventory.EquipmentSlot arg3, org.bukkit.util.Vector arg4) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getEntityId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isAttack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.EquipmentSlot getHand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.Vector getClickedRelativePosition() {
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
