/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractSkeleton.class, remap = false)
public abstract class Paperentity_CraftAbstractSkeletonMixin {

    public void setShouldBurnInDay(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldBurnInDay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
