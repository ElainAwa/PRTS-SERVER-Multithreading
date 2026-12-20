/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import net.minecraft.world.entity.animal.Chicken;
import org.bukkit.craftbukkit.v.entity.CraftChicken;

public final class PaperChickens {

    private PaperChickens() {
    }

    public static int getEggLayTime(CraftChicken chicken) {
        return handle(chicken).eggTime;
    }

    public static void setEggLayTime(CraftChicken chicken, int eggLayTime) {
        handle(chicken).eggTime = eggLayTime;
    }

    public static boolean isChickenJockey(CraftChicken chicken) {
        return handle(chicken).isChickenJockey();
    }

    public static void setIsChickenJockey(CraftChicken chicken, boolean chickenJockey) {
        handle(chicken).setChickenJockey(chickenJockey);
    }

    private static Chicken handle(CraftChicken chicken) {
        return chicken.getHandle();
    }
}
