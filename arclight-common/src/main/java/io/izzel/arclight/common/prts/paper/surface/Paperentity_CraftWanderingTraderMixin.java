/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftWanderingTrader.class, remap = false)
public abstract class Paperentity_CraftWanderingTraderMixin {

    public boolean canDrinkMilk() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean canDrinkPotion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getWanderingTowards() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCanDrinkMilk(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCanDrinkPotion(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWanderingTowards(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
