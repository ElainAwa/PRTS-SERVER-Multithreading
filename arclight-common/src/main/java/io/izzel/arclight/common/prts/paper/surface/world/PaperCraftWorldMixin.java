/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.world;

import io.izzel.arclight.common.prts.papersupport.PaperWorlds;
import net.minecraft.server.level.ServerLevel;
import org.bukkit.World;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftWorld.class, remap = false)
public abstract class PaperCraftWorldMixin {

    @Shadow
    public abstract ServerLevel getHandle();

    private CraftWorld self() {
        return (CraftWorld) (Object) this;
    }

    public boolean createExplosion(
            org.bukkit.entity.Entity arg0,
            org.bukkit.Location arg1,
            float arg2,
            boolean arg3,
            boolean arg4,
            boolean arg5
    ) {
        return PaperWorlds.createExplosion(this.self(), arg0, arg1, arg2, arg3, arg4, arg5);
    }

    public org.bukkit.Location findLightningRod(org.bukkit.Location arg0) {
        return PaperWorlds.findLightningRod(this.self(), arg0);
    }

    public org.bukkit.Location findLightningTarget(org.bukkit.Location arg0) {
        return PaperWorlds.findLightningTarget(this.self(), arg0);
    }

    public double getCoordinateScale() {
        return this.getHandle().dimensionType().coordinateScale();
    }

    public java.util.Collection getInfiniburn() {
        return PaperWorlds.infiniburn(this.self());
    }

    public org.bukkit.Raid getRaid(int arg0) {
        return PaperWorlds.raid(this.self(), arg0);
    }

    public int getSendViewDistance() {
        return ((World) (Object) this).getViewDistance();
    }

    public int getTickableTileEntityCount() {
        return PaperWorlds.tickableTileEntityCount(this.self());
    }

    public int getTileEntityCount() {
        return PaperWorlds.tileEntityCount(this.self());
    }

    public float getVoidDamageAmount() {
        return PaperWorlds.voidDamageAmount(this.self());
    }

    public double getVoidDamageMinBuildHeightOffset() {
        return PaperWorlds.voidDamageOffset(this.self());
    }

    public boolean hasStructureAt(io.papermc.paper.math.Position arg0, org.bukkit.generator.structure.Structure arg1) {
        return PaperWorlds.hasStructureAt(this.self(), arg0, arg1);
    }

    public boolean isDayTime() {
        return this.getHandle().isDay();
    }

    public boolean isFixedTime() {
        return this.getHandle().dimensionType().hasFixedTime();
    }

    public boolean isVoidDamageEnabled() {
        return PaperWorlds.voidDamageEnabled(this.self());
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
        return PaperWorlds.rayTrace(this.self(), arg0, arg1, arg2, arg3, arg4, arg5, arg6, arg7);
    }

    public org.bukkit.util.RayTraceResult rayTraceBlocks(
            io.papermc.paper.math.Position arg0,
            org.bukkit.util.Vector arg1,
            double arg2,
            org.bukkit.FluidCollisionMode arg3,
            boolean arg4,
            java.util.function.Predicate arg5
    ) {
        return PaperWorlds.rayTraceBlocks(this.self(), arg0, arg1, arg2, arg3, arg4, arg5);
    }

    public org.bukkit.util.RayTraceResult rayTraceEntities(
            io.papermc.paper.math.Position arg0,
            org.bukkit.util.Vector arg1,
            double arg2,
            double arg3,
            java.util.function.Predicate arg4
    ) {
        return PaperWorlds.rayTraceEntities(this.self(), arg0, arg1, arg2, arg3, arg4);
    }

    public void sendGameEvent(org.bukkit.entity.Entity arg0, org.bukkit.GameEvent arg1, org.bukkit.util.Vector arg2) {
        PaperWorlds.sendGameEvent(this.self(), arg0, arg1, arg2);
    }

    public void setSendViewDistance(int arg0) {
        PaperWorlds.setSendViewDistance(this.self(), arg0);
    }

    public void setSimulationDistance(int arg0) {
        PaperWorlds.setSimulationDistance(this.self(), arg0);
    }

    public void setViewDistance(int arg0) {
        PaperWorlds.setViewDistance(this.self(), arg0);
    }

    public void setVoidDamageAmount(float arg0) {
        PaperWorlds.setVoidDamageAmount(this.self(), arg0);
    }

    public void setVoidDamageEnabled(boolean arg0) {
        PaperWorlds.setVoidDamageEnabled(this.self(), arg0);
    }

    public void setVoidDamageMinBuildHeightOffset(double arg0) {
        PaperWorlds.setVoidDamageOffset(this.self(), arg0);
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
        PaperWorlds.spawnParticle(
            this.self(),
            arg0,
            arg1,
            arg2,
            arg3,
            arg4,
            arg5,
            arg6,
            arg7,
            arg8,
            arg9,
            arg10,
            arg11,
            arg12
        );
    }

    public org.bukkit.generator.BiomeProvider vanillaBiomeProvider() {
        return PaperWorlds.vanillaBiomeProvider(this.self());
    }
}
