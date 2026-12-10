/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerTradeEvent extends io.papermc.paper.event.player.PlayerPurchaseEvent {

    public PlayerTradeEvent(org.bukkit.entity.Player arg0, org.bukkit.entity.AbstractVillager arg1, org.bukkit.inventory.MerchantRecipe arg2, boolean arg3, boolean arg4) {
        super((org.bukkit.entity.Player) null, (org.bukkit.inventory.MerchantRecipe) null, false, false);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.AbstractVillager getVillager() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
