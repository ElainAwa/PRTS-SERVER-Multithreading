/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftDolphin;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftDolphin.class, remap = false)
public abstract class Paperentity_CraftDolphinMixin {

    private CraftDolphin self() {
        return (CraftDolphin) (Object) this;
    }

    public int getMoistness() {
        return PaperMobHelpers.Dolphins.getMoistness(this.self());
    }

    public Location getTreasureLocation() {
        return PaperMobHelpers.Dolphins.getTreasureLocation(this.self());
    }

    public boolean hasFish() {
        return PaperMobHelpers.Dolphins.hasFish(this.self());
    }

    public void setHasFish(boolean arg0) {
        PaperMobHelpers.Dolphins.setHasFish(this.self(), arg0);
    }

    public void setMoistness(int arg0) {
        PaperMobHelpers.Dolphins.setMoistness(this.self(), arg0);
    }

    public void setTreasureLocation(Location arg0) {
        PaperMobHelpers.Dolphins.setTreasureLocation(this.self(), arg0);
    }
}
