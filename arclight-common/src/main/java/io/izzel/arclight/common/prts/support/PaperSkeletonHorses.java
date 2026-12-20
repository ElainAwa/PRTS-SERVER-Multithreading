/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.bukkit.craftbukkit.v.entity.CraftSkeletonHorse;

public final class PaperSkeletonHorses {

    private PaperSkeletonHorses() {
    }

    public static boolean isTrap(CraftSkeletonHorse horse) {
        return horse.getHandle().isTrap();
    }

    public static void setTrap(CraftSkeletonHorse horse, boolean trap) {
        horse.getHandle().setTrap(trap);
    }
}
