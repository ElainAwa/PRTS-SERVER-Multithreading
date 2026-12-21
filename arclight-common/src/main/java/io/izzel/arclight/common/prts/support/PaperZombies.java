/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.monster.ZombieBridge;
import org.bukkit.craftbukkit.v.entity.CraftZombie;

public final class PaperZombies {

    private PaperZombies() {
    }

    public static boolean isDrowning(CraftZombie zombie) {
        return zombie.isConverting();
    }

    public static void startDrowning(CraftZombie zombie, int drownedConversionTime) {
        zombie.setConversionTime(drownedConversionTime);
    }

    public static void stopDrowning(CraftZombie zombie) {
        zombie.setConversionTime(-1);
    }

    public static boolean shouldBurnInDay(CraftZombie zombie) {
        return ((ZombieBridge) zombie.getHandle()).bridge$isSunSensitive();
    }

    public static void setShouldBurnInDay(CraftZombie zombie, boolean shouldBurnInDay) {
        ((ZombieBridge) zombie.getHandle()).bridge$setShouldBurnInDay(shouldBurnInDay);
    }

    public static boolean isArmsRaised(CraftZombie zombie) {
        return zombie.getHandle().isAggressive();
    }

    public static void setArmsRaised(CraftZombie zombie, boolean raised) {
        zombie.getHandle().setAggressive(raised);
    }

    public static boolean supportsBreakingDoors(CraftZombie zombie) {
        return zombie.getHandle().canBreakDoors();
    }
}
