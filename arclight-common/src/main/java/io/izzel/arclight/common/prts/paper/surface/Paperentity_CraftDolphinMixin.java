/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperDolphins;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftDolphin;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftDolphin.class, remap = false)
public abstract class Paperentity_CraftDolphinMixin {

    private CraftDolphin self() {
        return (CraftDolphin) (Object) this;
    }

    public int getMoistness() {
        return PaperDolphins.getMoistness(this.self());
    }

    public Location getTreasureLocation() {
        return PaperDolphins.getTreasureLocation(this.self());
    }

    public boolean hasFish() {
        return PaperDolphins.hasFish(this.self());
    }

    public void setHasFish(boolean arg0) {
        PaperDolphins.setHasFish(this.self(), arg0);
    }

    public void setMoistness(int arg0) {
        PaperDolphins.setMoistness(this.self(), arg0);
    }

    public void setTreasureLocation(Location arg0) {
        PaperDolphins.setTreasureLocation(this.self(), arg0);
    }
}
