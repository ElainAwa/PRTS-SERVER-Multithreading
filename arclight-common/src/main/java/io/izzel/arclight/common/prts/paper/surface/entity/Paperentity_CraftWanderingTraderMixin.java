/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftWanderingTrader;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftWanderingTrader.class, remap = false)
public abstract class Paperentity_CraftWanderingTraderMixin {

    private CraftWanderingTrader self() {
        return (CraftWanderingTrader) (Object) this;
    }

    public boolean canDrinkMilk() {
        return PaperMobHelpers.WanderingTraders.canDrinkMilk(this.self());
    }

    public boolean canDrinkPotion() {
        return PaperMobHelpers.WanderingTraders.canDrinkPotion(this.self());
    }

    public Location getWanderingTowards() {
        return PaperMobHelpers.WanderingTraders.getWanderingTowards(this.self());
    }

    public void setCanDrinkMilk(boolean arg0) {
        PaperMobHelpers.WanderingTraders.setCanDrinkMilk(this.self(), arg0);
    }

    public void setCanDrinkPotion(boolean arg0) {
        PaperMobHelpers.WanderingTraders.setCanDrinkPotion(this.self(), arg0);
    }

    public void setWanderingTowards(Location arg0) {
        PaperMobHelpers.WanderingTraders.setWanderingTowards(this.self(), arg0);
    }
}
