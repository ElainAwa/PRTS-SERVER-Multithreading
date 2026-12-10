/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface TileStateInventoryHolder extends org.bukkit.block.TileState, org.bukkit.inventory.BlockInventoryHolder {

    public org.bukkit.inventory.Inventory getInventory();

    public org.bukkit.inventory.Inventory getSnapshotInventory();
}
