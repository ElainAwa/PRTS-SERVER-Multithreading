/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Mob.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Mob.class, remap = false)
public interface PaperMobApiMixin {

    public default org.bukkit.inventory.EntityEquipment getEquipment() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.entity.Pathfinder getPathfinder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInDaylight() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lookAt(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lookAt(org.bukkit.Location arg0, float arg1, float arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lookAt(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lookAt(org.bukkit.entity.Entity arg0, float arg1, float arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lookAt(double arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lookAt(double arg0, double arg1, double arg2, float arg3, float arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getHeadRotationSpeed() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getMaxHeadPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLootTable(org.bukkit.loot.LootTable arg0, long arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isAggressive() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setAggressive(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isLeftHanded() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLeftHanded(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getPossibleExperienceReward() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
