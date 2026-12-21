/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftSkeleton;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftSkeleton.class, remap = false)
public abstract class Paperentity_CraftSkeletonMixin {

    private CraftSkeleton self() {
        return (CraftSkeleton) (Object) this;
    }

    public int inPowderedSnowTime() {
        return PaperMobHelpers.Skeletons.inPowderedSnowTime(this.self());
    }
}
