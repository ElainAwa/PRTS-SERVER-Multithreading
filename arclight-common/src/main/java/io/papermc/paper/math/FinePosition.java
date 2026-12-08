/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.math;

import org.bukkit.util.NumberConversions;

/**
 * A position on fractional coordinates.
 */
public interface FinePosition extends Position {

    @Override
    default int blockX() {
        return NumberConversions.floor(x());
    }

    @Override
    default int blockY() {
        return NumberConversions.floor(y());
    }

    @Override
    default int blockZ() {
        return NumberConversions.floor(z());
    }

    @Override
    default boolean isBlock() {
        return false;
    }

    @Override
    default boolean isFine() {
        return true;
    }

    @Override
    default BlockPosition toBlock() {
        return new BlockPositionImpl(blockX(), blockY(), blockZ());
    }

    @Override
    default FinePosition offset(int x, int y, int z) {
        return offset((double) x, (double) y, (double) z);
    }

    @Override
    default FinePosition offset(double x, double y, double z) {
        if (x == 0.0D && y == 0.0D && z == 0.0D) {
            return this;
        }
        return new FinePositionImpl(this.x() + x, this.y() + y, this.z() + z);
    }
}
