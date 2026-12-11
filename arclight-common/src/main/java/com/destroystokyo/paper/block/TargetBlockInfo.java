/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class TargetBlockInfo {

    public TargetBlockInfo(org.bukkit.block.Block arg0, org.bukkit.block.BlockFace arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Block getBlock() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.BlockFace getBlockFace() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Block getRelativeBlock() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public enum FluidMode {
        NEVER,
        SOURCE_ONLY,
        ALWAYS;

        public final org.bukkit.FluidCollisionMode bukkit = null;
    }
}
