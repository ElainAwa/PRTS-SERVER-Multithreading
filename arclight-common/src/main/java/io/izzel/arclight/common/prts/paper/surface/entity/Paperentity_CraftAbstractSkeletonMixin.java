/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftAbstractSkeleton;
import org.bukkit.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractSkeleton.class, remap = false)
public abstract class Paperentity_CraftAbstractSkeletonMixin {

    private CraftAbstractSkeleton self() {
        return (CraftAbstractSkeleton) (Object) this;
    }

    public void rangedAttack(LivingEntity arg0, float arg1) {
        PaperMobHelpers.Skeletons.rangedAttack(this.self(), arg0, arg1);
    }

    public void setChargingAttack(boolean arg0) {
        PaperMobHelpers.Skeletons.setChargingAttack(this.self(), arg0);
    }

    public void setShouldBurnInDay(boolean arg0) {
        PaperMobHelpers.Skeletons.setShouldBurnInDay(this.self(), arg0);
    }

    public boolean shouldBurnInDay() {
        return PaperMobHelpers.Skeletons.shouldBurnInDay(this.self());
    }
}
