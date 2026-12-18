/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftMob.class, remap = false)
public abstract class Paperentity_CraftMobMixin {

    public int getHeadRotationSpeed() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMaxHeadPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.entity.Pathfinder getPathfinder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getPossibleExperienceReward() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isAggressive() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInDaylight() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isLeftHanded() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lookAt(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lookAt(double arg0, double arg1, double arg2, float arg3, float arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lookAt(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lookAt(org.bukkit.Location arg0, float arg1, float arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lookAt(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lookAt(org.bukkit.entity.Entity arg0, float arg1, float arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setAggressive(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLeftHanded(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLootTable(org.bukkit.loot.LootTable arg0, long arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
