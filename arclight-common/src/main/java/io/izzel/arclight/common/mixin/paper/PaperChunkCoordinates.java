/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper;

import org.bukkit.Location;
import org.bukkit.block.Block;

final class PaperChunkCoordinates {

    private PaperChunkCoordinates() {
    }

    static int chunkX(Location location) {
        return (int) Math.floor(location.getX()) >> 4;
    }

    static int chunkZ(Location location) {
        return (int) Math.floor(location.getZ()) >> 4;
    }

    static int chunkX(Block block) {
        return block.getX() >> 4;
    }

    static int chunkZ(Block block) {
        return block.getZ() >> 4;
    }
}
