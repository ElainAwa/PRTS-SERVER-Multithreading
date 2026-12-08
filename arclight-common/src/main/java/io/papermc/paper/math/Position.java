/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.math;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;

/**
 * A block or fine position.
 */
public interface Position {

    FinePosition FINE_ZERO = fine(0.0D, 0.0D, 0.0D);

    BlockPosition BLOCK_ZERO = block(0, 0, 0);

    int blockX();

    int blockY();

    int blockZ();

    double x();

    double y();

    double z();

    boolean isBlock();

    boolean isFine();

    default boolean isFinite() {
        return Double.isFinite(x()) && Double.isFinite(y()) && Double.isFinite(z());
    }

    Position offset(int x, int y, int z);

    FinePosition offset(double x, double y, double z);

    default FinePosition toCenter() {
        return new FinePositionImpl(blockX() + 0.5D, blockY() + 0.5D, blockZ() + 0.5D);
    }

    BlockPosition toBlock();

    default Vector toVector() {
        return new Vector(x(), y(), z());
    }

    default Location toLocation(World world) {
        return new Location(world, x(), y(), z());
    }

    static BlockPosition block(int x, int y, int z) {
        return new BlockPositionImpl(x, y, z);
    }

    static BlockPosition block(Location location) {
        return new BlockPositionImpl(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    static FinePosition fine(double x, double y, double z) {
        return new FinePositionImpl(x, y, z);
    }

    static FinePosition fine(Location location) {
        return new FinePositionImpl(location.getX(), location.getY(), location.getZ());
    }
}
