/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface LockableTileState extends org.bukkit.block.TileState, org.bukkit.block.Lockable, org.bukkit.Nameable {
}
