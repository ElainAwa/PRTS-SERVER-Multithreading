/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperWanderingTraders;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftWanderingTrader;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftWanderingTrader.class, remap = false)
public abstract class Paperentity_CraftWanderingTraderMixin {

    private CraftWanderingTrader self() {
        return (CraftWanderingTrader) (Object) this;
    }

    public boolean canDrinkMilk() {
        return PaperWanderingTraders.canDrinkMilk(this.self());
    }

    public boolean canDrinkPotion() {
        return PaperWanderingTraders.canDrinkPotion(this.self());
    }

    public Location getWanderingTowards() {
        return PaperWanderingTraders.getWanderingTowards(this.self());
    }

    public void setCanDrinkMilk(boolean arg0) {
        PaperWanderingTraders.setCanDrinkMilk(this.self(), arg0);
    }

    public void setCanDrinkPotion(boolean arg0) {
        PaperWanderingTraders.setCanDrinkPotion(this.self(), arg0);
    }

    public void setWanderingTowards(Location arg0) {
        PaperWanderingTraders.setWanderingTowards(this.self(), arg0);
    }
}
