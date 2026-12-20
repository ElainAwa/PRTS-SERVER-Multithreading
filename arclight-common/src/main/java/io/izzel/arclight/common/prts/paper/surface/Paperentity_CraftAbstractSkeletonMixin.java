/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperSkeletons;
import org.bukkit.craftbukkit.v.entity.CraftAbstractSkeleton;
import org.bukkit.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractSkeleton.class, remap = false)
public abstract class Paperentity_CraftAbstractSkeletonMixin {

    private CraftAbstractSkeleton self() {
        return (CraftAbstractSkeleton) (Object) this;
    }

    public void rangedAttack(LivingEntity arg0, float arg1) {
        PaperSkeletons.rangedAttack(this.self(), arg0, arg1);
    }

    public void setChargingAttack(boolean arg0) {
        PaperSkeletons.setChargingAttack(this.self(), arg0);
    }

    public void setShouldBurnInDay(boolean arg0) {
        PaperSkeletons.setShouldBurnInDay(this.self(), arg0);
    }

    public boolean shouldBurnInDay() {
        return PaperSkeletons.shouldBurnInDay(this.self());
    }
}
