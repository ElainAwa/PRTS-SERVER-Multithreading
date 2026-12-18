/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.CraftRegionAccessor.class, remap = false)
public abstract class PaperCraftRegionAccessorMixin {

    public org.bukkit.block.Biome getComputedBiome(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.block.fluid.FluidData getFluidData(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.NamespacedKey getKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.world.MoonPhase getMoonPhase() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasCollisionsIn(org.bukkit.util.BoundingBox arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean lineOfSightExists(org.bukkit.Location arg0, org.bukkit.Location arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
