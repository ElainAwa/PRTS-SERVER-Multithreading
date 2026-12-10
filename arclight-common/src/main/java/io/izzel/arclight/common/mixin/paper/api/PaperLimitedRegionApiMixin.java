/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.generator.LimitedRegion.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.generator.LimitedRegion.class, remap = false)
public interface PaperLimitedRegionApiMixin {

    public default void setBlockData(org.bukkit.util.Vector arg0, org.bukkit.block.data.BlockData arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBlockState(int arg0, int arg1, int arg2, org.bukkit.block.BlockState arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBlockState(org.bukkit.util.Vector arg0, org.bukkit.block.BlockState arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.BlockState getBlockState(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void scheduleBlockUpdate(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void scheduleBlockUpdate(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void scheduleFluidUpdate(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void scheduleFluidUpdate(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.World getWorld() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.data.BlockData getBlockData(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getCenterChunkX() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getCenterBlockX() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getCenterChunkZ() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getCenterBlockZ() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
