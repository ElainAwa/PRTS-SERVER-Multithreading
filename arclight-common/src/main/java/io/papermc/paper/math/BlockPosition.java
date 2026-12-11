/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.math;

import org.bukkit.Axis;
import org.bukkit.block.BlockFace;

/**
 * A position on whole block coordinates.
 */
public interface BlockPosition extends Position {

    @Override
    default double x() {
        return blockX();
    }

    @Override
    default double y() {
        return blockY();
    }

    @Override
    default double z() {
        return blockZ();
    }

    @Override
    default boolean isBlock() {
        return true;
    }

    @Override
    default boolean isFine() {
        return false;
    }

    @Override
    default BlockPosition toBlock() {
        return this;
    }

    @Override
    default BlockPosition offset(int x, int y, int z) {
        if (x == 0 && y == 0 && z == 0) {
            return this;
        }
        return new BlockPositionImpl(blockX() + x, blockY() + y, blockZ() + z);
    }

    @Override
    default FinePosition offset(double x, double y, double z) {
        return new FinePositionImpl(blockX() + x, blockY() + y, blockZ() + z);
    }

    default BlockPosition offset(BlockFace face) {
        return offset(face, 1);
    }

    default BlockPosition offset(BlockFace face, int amount) {
        if (amount == 0) {
            return this;
        }
        return new BlockPositionImpl(
                blockX() + face.getModX() * amount,
                blockY() + face.getModY() * amount,
                blockZ() + face.getModZ() * amount);
    }

    default BlockPosition offset(Axis axis, int amount) {
        if (amount == 0) {
            return this;
        }
        return switch (axis) {
            case X -> new BlockPositionImpl(blockX() + amount, blockY(), blockZ());
            case Y -> new BlockPositionImpl(blockX(), blockY() + amount, blockZ());
            case Z -> new BlockPositionImpl(blockX(), blockY(), blockZ() + amount);
        };
    }
}
