/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftSlime;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftSlime.class, remap = false)
public abstract class Paperentity_CraftSlimeMixin {

    private CraftSlime self() {
        return (CraftSlime) (Object) this;
    }

    public boolean canWander() {
        return PaperMobHelpers.Slimes.canWander(this.self());
    }

    public void setWander(boolean arg0) {
        PaperMobHelpers.Slimes.setWander(this.self(), arg0);
    }
}
