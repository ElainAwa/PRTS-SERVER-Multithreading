/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftBat;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftBat.class, remap = false)
public abstract class Paperentity_CraftBatMixin {

    private CraftBat self() {
        return (CraftBat) (Object) this;
    }

    public org.bukkit.Location getTargetLocation() {
        return PaperMobHelpers.Bats.getTargetLocation(this.self());
    }

    public void setTargetLocation(org.bukkit.Location arg0) {
        PaperMobHelpers.Bats.setTargetLocation(this.self(), arg0);
    }
}
