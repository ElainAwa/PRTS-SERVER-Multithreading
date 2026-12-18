/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import net.minecraft.server.level.ServerLevel;
import org.bukkit.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.CraftWorld.class, remap = false)
public abstract class PaperCraftWorldMixin {

    @Shadow
    public abstract ServerLevel getHandle();

    public boolean createExplosion(
            org.bukkit.entity.Entity arg0,
            org.bukkit.Location arg1,
            float arg2,
            boolean arg3,
            boolean arg4,
            boolean arg5
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location findLightningRod(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location findLightningTarget(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getCoordinateScale() {
        return this.getHandle().dimensionType().coordinateScale();
    }

    public java.util.Collection getInfiniburn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Raid getRaid(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getSendViewDistance() {
        return ((World) (Object) this).getViewDistance();
    }

    public int getTickableTileEntityCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getTileEntityCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getVoidDamageAmount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getVoidDamageMinBuildHeightOffset() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasStructureAt(io.papermc.paper.math.Position arg0, org.bukkit.generator.structure.Structure arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isDayTime() {
        return this.getHandle().isDay();
    }

    public boolean isFixedTime() {
        return this.getHandle().dimensionType().hasFixedTime();
    }

    public boolean isVoidDamageEnabled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.RayTraceResult rayTrace(
            io.papermc.paper.math.Position arg0,
            org.bukkit.util.Vector arg1,
            double arg2,
            org.bukkit.FluidCollisionMode arg3,
            boolean arg4,
            double arg5,
            java.util.function.Predicate arg6,
            java.util.function.Predicate arg7
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.RayTraceResult rayTraceBlocks(
            io.papermc.paper.math.Position arg0,
            org.bukkit.util.Vector arg1,
            double arg2,
            org.bukkit.FluidCollisionMode arg3,
            boolean arg4,
            java.util.function.Predicate arg5
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.RayTraceResult rayTraceEntities(
            io.papermc.paper.math.Position arg0,
            org.bukkit.util.Vector arg1,
            double arg2,
            double arg3,
            java.util.function.Predicate arg4
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendGameEvent(org.bukkit.entity.Entity arg0, org.bukkit.GameEvent arg1, org.bukkit.util.Vector arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSendViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSimulationDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setVoidDamageAmount(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setVoidDamageEnabled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setVoidDamageMinBuildHeightOffset(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void spawnParticle(
            org.bukkit.Particle arg0,
            java.util.List arg1,
            org.bukkit.entity.Player arg2,
            double arg3,
            double arg4,
            double arg5,
            int arg6,
            double arg7,
            double arg8,
            double arg9,
            double arg10,
            java.lang.Object arg11,
            boolean arg12
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.generator.BiomeProvider vanillaBiomeProvider() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
