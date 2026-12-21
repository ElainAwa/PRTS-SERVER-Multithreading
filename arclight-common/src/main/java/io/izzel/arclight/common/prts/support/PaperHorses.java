/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.animal.horse.AbstractHorseBridge;
import org.bukkit.craftbukkit.v.entity.CraftAbstractHorse;

public final class PaperHorses {

    private PaperHorses() {
    }

    public static boolean isEatingGrass(CraftAbstractHorse horse) {
        return horse.getHandle().isEating();
    }

    public static void setEatingGrass(CraftAbstractHorse horse, boolean eating) {
        horse.getHandle().setEating(eating);
    }

    public static boolean isRearing(CraftAbstractHorse horse) {
        return horse.getHandle().isStanding();
    }

    public static void setRearing(CraftAbstractHorse horse, boolean rearing) {
        horse.getHandle().setStanding(rearing);
    }

    public static boolean isEating(CraftAbstractHorse horse) {
        return ((AbstractHorseBridge) horse.getHandle()).bridge$isMouthOpen();
    }

    public static void setEating(CraftAbstractHorse horse, boolean eating) {
        ((AbstractHorseBridge) horse.getHandle()).bridge$setMouthOpen(eating);
    }
}
