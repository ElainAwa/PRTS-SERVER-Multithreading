/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftDolphin;
import org.bukkit.craftbukkit.v.util.CraftLocation;

public final class PaperDolphins {

    private PaperDolphins() {
    }

    public static int getMoistness(CraftDolphin dolphin) {
        return dolphin.getHandle().getMoistnessLevel();
    }

    public static void setMoistness(CraftDolphin dolphin, int moistness) {
        dolphin.getHandle().setMoisntessLevel(moistness);
    }

    public static void setHasFish(CraftDolphin dolphin, boolean hasFish) {
        dolphin.getHandle().setGotFish(hasFish);
    }

    public static boolean hasFish(CraftDolphin dolphin) {
        return dolphin.getHandle().gotFish();
    }

    public static Location getTreasureLocation(CraftDolphin dolphin) {
        return CraftLocation.toBukkit(dolphin.getHandle().getTreasurePos(), dolphin.getWorld());
    }

    public static void setTreasureLocation(CraftDolphin dolphin, Location location) {
        dolphin.getHandle().setTreasurePos(CraftLocation.toBlockPosition(location));
    }
}
