/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.RegionAccessor.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.RegionAccessor.class, remap = false)
public interface PaperRegionAccessorApiMixin {

    public default org.bukkit.block.Biome getComputedBiome(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.block.fluid.FluidData getFluidData(int arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.block.fluid.FluidData getFluidData(io.papermc.paper.math.Position arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.block.fluid.FluidData getFluidData(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T extends org.bukkit.entity.Entity> T spawn(
            org.bukkit.Location arg0, java.lang.Class<T> arg1, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg2) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T extends org.bukkit.entity.Entity> T spawn(
            org.bukkit.Location arg0, java.lang.Class<T> arg1, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg2, java.util.function.Consumer<? super T> arg3) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity spawnEntity(
            org.bukkit.Location arg0, org.bukkit.entity.EntityType arg1, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity spawnEntity(
            org.bukkit.Location arg0, org.bukkit.entity.EntityType arg1, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg2, java.util.function.Consumer<? super org.bukkit.entity.Entity> arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T extends org.bukkit.entity.Entity> T spawn(
            org.bukkit.Location arg0, java.lang.Class<T> arg1, java.util.function.Consumer<? super T> arg2, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg3) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.world.MoonPhase getMoonPhase() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.NamespacedKey getKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean lineOfSightExists(org.bukkit.Location arg0, org.bukkit.Location arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasCollisionsIn(org.bukkit.util.BoundingBox arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
