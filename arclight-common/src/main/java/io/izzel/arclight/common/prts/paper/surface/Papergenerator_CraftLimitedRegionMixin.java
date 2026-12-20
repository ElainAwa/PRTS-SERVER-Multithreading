/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperLimitedRegions;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.craftbukkit.v.generator.CraftLimitedRegion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.generator.CraftLimitedRegion.class, remap = false)
public abstract class Papergenerator_CraftLimitedRegionMixin {

    @Shadow
    private int centerChunkX;

    @Shadow
    private int centerChunkZ;

    private CraftLimitedRegion self() {
        return (CraftLimitedRegion) (Object) this;
    }

    public int getCenterChunkX() {
        return this.centerChunkX;
    }

    public int getCenterChunkZ() {
        return this.centerChunkZ;
    }

    public World getWorld() {
        return PaperLimitedRegions.getWorld(this.self());
    }

    public void scheduleBlockUpdate(int arg0, int arg1, int arg2) {
        PaperLimitedRegions.scheduleBlockUpdate(this.self(), arg0, arg1, arg2);
    }

    public void scheduleFluidUpdate(int arg0, int arg1, int arg2) {
        PaperLimitedRegions.scheduleFluidUpdate(this.self(), arg0, arg1, arg2);
    }

    public void setBlockState(int arg0, int arg1, int arg2, BlockState arg3) {
        PaperLimitedRegions.setBlockState(this.self(), arg0, arg1, arg2, arg3);
    }
}
