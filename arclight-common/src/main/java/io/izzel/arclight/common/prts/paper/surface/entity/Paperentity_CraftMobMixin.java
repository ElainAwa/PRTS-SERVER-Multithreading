/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobs;
import org.bukkit.craftbukkit.v.entity.CraftMob;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftMob.class, remap = false)
public abstract class Paperentity_CraftMobMixin {

    private CraftMob self() {
        return (CraftMob) (Object) this;
    }

    public int getHeadRotationSpeed() {
        return PaperMobs.getHeadRotationSpeed(this.self());
    }

    public int getMaxHeadPitch() {
        return PaperMobs.getMaxHeadPitch(this.self());
    }

    public com.destroystokyo.paper.entity.Pathfinder getPathfinder() {
        return PaperMobs.getPathfinder(this.self());
    }

    public int getPossibleExperienceReward() {
        return PaperMobs.getPossibleExperienceReward(this.self());
    }

    public boolean isAggressive() {
        return PaperMobs.isAggressive(this.self());
    }

    public boolean isInDaylight() {
        return PaperMobs.isInDaylight(this.self());
    }

    public boolean isLeftHanded() {
        return PaperMobs.isLeftHanded(this.self());
    }

    public void lookAt(double x, double y, double z) {
        PaperMobs.lookAt(this.self(), x, y, z);
    }

    public void lookAt(double x, double y, double z, float headRotationSpeed, float maxHeadPitch) {
        PaperMobs.lookAt(this.self(), x, y, z, headRotationSpeed, maxHeadPitch);
    }

    public void lookAt(org.bukkit.Location location) {
        PaperMobs.lookAt(this.self(), location);
    }

    public void lookAt(org.bukkit.Location location, float headRotationSpeed, float maxHeadPitch) {
        PaperMobs.lookAt(this.self(), location, headRotationSpeed, maxHeadPitch);
    }

    public void lookAt(org.bukkit.entity.Entity entity) {
        PaperMobs.lookAt(this.self(), entity);
    }

    public void lookAt(org.bukkit.entity.Entity entity, float headRotationSpeed, float maxHeadPitch) {
        PaperMobs.lookAt(this.self(), entity, headRotationSpeed, maxHeadPitch);
    }

    public void setAggressive(boolean aggressive) {
        PaperMobs.setAggressive(this.self(), aggressive);
    }

    public void setLeftHanded(boolean leftHanded) {
        PaperMobs.setLeftHanded(this.self(), leftHanded);
    }

    public void setLootTable(org.bukkit.loot.LootTable table, long seed) {
        PaperMobs.setLootTable(this.self(), table, seed);
    }
}
