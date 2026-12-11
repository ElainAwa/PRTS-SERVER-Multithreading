/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.inventory;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ArmoredHorseInventory extends org.bukkit.inventory.AbstractHorseInventory {

    public org.bukkit.inventory.ItemStack getArmor();

    public void setArmor(org.bukkit.inventory.ItemStack arg0);
}
