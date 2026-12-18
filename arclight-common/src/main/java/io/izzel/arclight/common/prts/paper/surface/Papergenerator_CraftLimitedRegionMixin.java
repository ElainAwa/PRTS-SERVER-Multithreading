/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.generator.CraftLimitedRegion.class, remap = false)
public abstract class Papergenerator_CraftLimitedRegionMixin {

    public int getCenterChunkX() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getCenterChunkZ() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.World getWorld() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void scheduleBlockUpdate(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void scheduleFluidUpdate(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBlockState(int arg0, int arg1, int arg2, org.bukkit.block.BlockState arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
