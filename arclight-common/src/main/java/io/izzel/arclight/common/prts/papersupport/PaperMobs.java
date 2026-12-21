/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.MobBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.entity.CraftMob;
import org.bukkit.entity.Entity;
import org.bukkit.loot.LootTable;

public final class PaperMobs {

    private PaperMobs() {
    }

    public static int getHeadRotationSpeed(CraftMob mob) {
        return handle(mob).getHeadRotSpeed();
    }

    public static int getMaxHeadPitch(CraftMob mob) {
        return handle(mob).getMaxHeadXRot();
    }

    public static int getPossibleExperienceReward(CraftMob mob) {
        Mob handle = handle(mob);
        return handle.getExperienceReward((ServerLevel) handle.level(), null);
    }

    public static boolean isAggressive(CraftMob mob) {
        return handle(mob).isAggressive();
    }

    public static boolean isInDaylight(CraftMob mob) {
        return ((MobBridge) handle(mob)).bridge$isSunBurnTick();
    }

    public static boolean isLeftHanded(CraftMob mob) {
        return handle(mob).isLeftHanded();
    }

    public static void lookAt(CraftMob mob, double x, double y, double z) {
        handle(mob).getLookControl().setLookAt(x, y, z);
    }

    public static void lookAt(CraftMob mob, double x, double y, double z, float headRotationSpeed, float maxHeadPitch) {
        handle(mob).getLookControl().setLookAt(x, y, z, headRotationSpeed, maxHeadPitch);
    }

    public static void lookAt(CraftMob mob, Location location) {
        Preconditions.checkNotNull(location, "location cannot be null");
        Preconditions.checkArgument(location.getWorld().equals(mob.getWorld()), "location in a different world");
        handle(mob).getLookControl().setLookAt(location.getX(), location.getY(), location.getZ());
    }

    public static void lookAt(CraftMob mob, Location location, float headRotationSpeed, float maxHeadPitch) {
        Preconditions.checkNotNull(location, "location cannot be null");
        Preconditions.checkArgument(location.getWorld().equals(mob.getWorld()), "location in a different world");
        handle(mob).getLookControl().setLookAt(location.getX(), location.getY(), location.getZ(), headRotationSpeed, maxHeadPitch);
    }

    public static void lookAt(CraftMob mob, Entity entity) {
        Preconditions.checkNotNull(entity, "entity cannot be null");
        Preconditions.checkArgument(entity.getWorld().equals(mob.getWorld()), "entity in a different world");
        handle(mob).getLookControl().setLookAt(((CraftEntity) entity).getHandle());
    }

    public static void lookAt(CraftMob mob, Entity entity, float headRotationSpeed, float maxHeadPitch) {
        Preconditions.checkNotNull(entity, "entity cannot be null");
        Preconditions.checkArgument(entity.getWorld().equals(mob.getWorld()), "entity in a different world");
        handle(mob).getLookControl().setLookAt(((CraftEntity) entity).getHandle(), headRotationSpeed, maxHeadPitch);
    }

    public static void setAggressive(CraftMob mob, boolean aggressive) {
        handle(mob).setAggressive(aggressive);
    }

    public static void setLeftHanded(CraftMob mob, boolean leftHanded) {
        handle(mob).setLeftHanded(leftHanded);
    }

    public static void setLootTable(CraftMob mob, LootTable table, long seed) {
        mob.setLootTable(table);
        mob.setSeed(seed);
    }

    public static com.destroystokyo.paper.entity.Pathfinder getPathfinder(CraftMob mob) {
        return PaperPathfinders.get(mob);
    }

    private static Mob handle(CraftMob mob) {
        return (Mob) mob.getHandle();
    }
}
