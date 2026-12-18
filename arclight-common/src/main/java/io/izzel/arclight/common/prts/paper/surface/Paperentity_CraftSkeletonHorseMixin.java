/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftSkeletonHorse.class, remap = false)
public abstract class Paperentity_CraftSkeletonHorseMixin {

    public boolean isTrap() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTrap(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
