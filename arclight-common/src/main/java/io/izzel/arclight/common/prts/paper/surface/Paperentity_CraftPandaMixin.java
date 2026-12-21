/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperPandas;
import org.bukkit.craftbukkit.v.entity.CraftPanda;
import org.bukkit.entity.Panda;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPanda.class, remap = false)
public abstract class Paperentity_CraftPandaMixin {

    private CraftPanda self() {
        return (CraftPanda) (Object) this;
    }

    public Panda.Gene getCombinedGene() {
        return PaperPandas.getCombinedGene(this.self());
    }

    public int getEatingTicks() {
        return PaperPandas.getEatingTicks(this.self());
    }

    public int getSneezeTicks() {
        return PaperPandas.getSneezeTicks(this.self());
    }

    public void setEatingTicks(int arg0) {
        PaperPandas.setEatingTicks(this.self(), arg0);
    }

    public void setSneezeTicks(int arg0) {
        PaperPandas.setSneezeTicks(this.self(), arg0);
    }

    public void setUnhappyTicks(int arg0) {
        PaperPandas.setUnhappyTicks(this.self(), arg0);
    }
}
