/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMushroomCows;
import org.bukkit.craftbukkit.v.entity.CraftMushroomCow;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftMushroomCow.class, remap = false)
public abstract class Paperentity_CraftMushroomCowMixin {

    private CraftMushroomCow self() {
        return (CraftMushroomCow) (Object) this;
    }

    public boolean addEffectToNextStew(io.papermc.paper.potion.SuspiciousEffectEntry arg0, boolean arg1) {
        return PaperMushroomCows.addEffectToNextStew(this.self(), arg0, arg1);
    }

    public java.util.List getStewEffects() {
        return PaperMushroomCows.getStewEffects(this.self());
    }

    public void setStewEffects(java.util.List arg0) {
        PaperMushroomCows.setStewEffects(this.self(), arg0);
    }
}
