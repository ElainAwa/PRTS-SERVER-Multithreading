/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface MovingPiston extends org.bukkit.block.TileState {

    public org.bukkit.block.data.BlockData getMovingBlock();

    public org.bukkit.block.BlockFace getDirection();

    public boolean isExtending();

    public boolean isPistonHead();
}
