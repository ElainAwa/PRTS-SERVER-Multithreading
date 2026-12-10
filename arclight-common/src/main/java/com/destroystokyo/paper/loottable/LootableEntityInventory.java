/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.loottable;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface LootableEntityInventory extends com.destroystokyo.paper.loottable.LootableInventory {

    public org.bukkit.entity.Entity getEntity();
}
