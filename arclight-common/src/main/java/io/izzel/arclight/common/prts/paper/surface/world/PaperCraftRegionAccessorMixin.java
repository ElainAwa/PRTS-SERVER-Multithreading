/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.world;

import io.izzel.arclight.common.prts.papersupport.PaperRegions;
import org.bukkit.craftbukkit.v.CraftRegionAccessor;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftRegionAccessor.class, remap = false)
public abstract class PaperCraftRegionAccessorMixin {

    private CraftRegionAccessor self() {
        return (CraftRegionAccessor) (Object) this;
    }

    public org.bukkit.block.Biome getComputedBiome(int arg0, int arg1, int arg2) {
        return PaperRegions.computedBiome(this.self(), arg0, arg1, arg2);
    }

    public io.papermc.paper.block.fluid.FluidData getFluidData(int arg0, int arg1, int arg2) {
        return PaperRegions.fluidData(this.self(), arg0, arg1, arg2);
    }

    public org.bukkit.NamespacedKey getKey() {
        return PaperRegions.key(this.self());
    }

    public io.papermc.paper.world.MoonPhase getMoonPhase() {
        return PaperRegions.moonPhase(this.self());
    }

    public boolean hasCollisionsIn(org.bukkit.util.BoundingBox arg0) {
        return PaperRegions.hasCollisions(this.self(), arg0);
    }

    public boolean lineOfSightExists(org.bukkit.Location arg0, org.bukkit.Location arg1) {
        return PaperRegions.lineOfSight(this.self(), arg0, arg1);
    }
}
