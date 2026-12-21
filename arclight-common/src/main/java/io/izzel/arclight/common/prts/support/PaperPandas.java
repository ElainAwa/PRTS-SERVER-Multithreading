/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.animal.PandaBridge;
import org.bukkit.craftbukkit.v.entity.CraftPanda;
import org.bukkit.entity.Panda;

public final class PaperPandas {

    private PaperPandas() {
    }

    public static void setSneezeTicks(CraftPanda panda, int ticks) {
        panda.getHandle().setSneezeCounter(ticks);
    }

    public static int getSneezeTicks(CraftPanda panda) {
        return panda.getHandle().getSneezeCounter();
    }

    public static void setEatingTicks(CraftPanda panda, int ticks) {
        ((PandaBridge) panda.getHandle()).bridge$setEatCounter(ticks);
    }

    public static int getEatingTicks(CraftPanda panda) {
        return ((PandaBridge) panda.getHandle()).bridge$getEatCounter();
    }

    public static void setUnhappyTicks(CraftPanda panda, int ticks) {
        panda.getHandle().setUnhappyCounter(ticks);
    }

    public static Panda.Gene getCombinedGene(CraftPanda panda) {
        return CraftPanda.fromNms(panda.getHandle().getVariant());
    }
}
