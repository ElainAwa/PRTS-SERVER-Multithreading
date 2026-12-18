/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEvoker.class, remap = false)
public abstract class Paperentity_CraftEvokerMixin {

    public org.bukkit.entity.Sheep getWololoTarget() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWololoTarget(org.bukkit.entity.Sheep arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
