/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftPanda;
import org.bukkit.entity.Panda;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPanda.class, remap = false)
public abstract class Paperentity_CraftPandaMixin {

    private CraftPanda self() {
        return (CraftPanda) (Object) this;
    }

    public Panda.Gene getCombinedGene() {
        return PaperMobHelpers.Pandas.getCombinedGene(this.self());
    }

    public int getEatingTicks() {
        return PaperMobHelpers.Pandas.getEatingTicks(this.self());
    }

    public int getSneezeTicks() {
        return PaperMobHelpers.Pandas.getSneezeTicks(this.self());
    }

    public void setEatingTicks(int arg0) {
        PaperMobHelpers.Pandas.setEatingTicks(this.self(), arg0);
    }

    public void setSneezeTicks(int arg0) {
        PaperMobHelpers.Pandas.setSneezeTicks(this.self(), arg0);
    }

    public void setUnhappyTicks(int arg0) {
        PaperMobHelpers.Pandas.setUnhappyTicks(this.self(), arg0);
    }
}
