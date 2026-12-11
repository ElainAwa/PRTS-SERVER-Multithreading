/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerArmSwingEvent extends org.bukkit.event.player.PlayerAnimationEvent {

    public PlayerArmSwingEvent(org.bukkit.entity.Player arg0, org.bukkit.inventory.EquipmentSlot arg1) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.EquipmentSlot getHand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
