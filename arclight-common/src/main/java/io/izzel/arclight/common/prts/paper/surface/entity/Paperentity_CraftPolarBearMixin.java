/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftPolarBear;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPolarBear.class, remap = false)
public abstract class Paperentity_CraftPolarBearMixin {

    private CraftPolarBear self() {
        return (CraftPolarBear) (Object) this;
    }

    public boolean isStanding() {
        return PaperMobHelpers.PolarBears.isStanding(this.self());
    }

    public void setStanding(boolean arg0) {
        PaperMobHelpers.PolarBears.setStanding(this.self(), arg0);
    }
}
