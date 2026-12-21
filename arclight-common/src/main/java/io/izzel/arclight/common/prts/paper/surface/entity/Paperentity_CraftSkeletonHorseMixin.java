/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftSkeletonHorse;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftSkeletonHorse.class, remap = false)
public abstract class Paperentity_CraftSkeletonHorseMixin {

    private CraftSkeletonHorse self() {
        return (CraftSkeletonHorse) (Object) this;
    }

    public boolean isTrap() {
        return PaperMobHelpers.SkeletonHorses.isTrap(this.self());
    }

    public void setTrap(boolean arg0) {
        PaperMobHelpers.SkeletonHorses.setTrap(this.self(), arg0);
    }
}
