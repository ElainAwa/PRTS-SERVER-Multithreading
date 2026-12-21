/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperEvokers;
import org.bukkit.craftbukkit.v.entity.CraftEvoker;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEvoker.class, remap = false)
public abstract class Paperentity_CraftEvokerMixin {

    private CraftEvoker self() {
        return (CraftEvoker) (Object) this;
    }

    public org.bukkit.entity.Sheep getWololoTarget() {
        return PaperEvokers.getWololoTarget(this.self());
    }

    public void setWololoTarget(org.bukkit.entity.Sheep arg0) {
        PaperEvokers.setWololoTarget(this.self(), arg0);
    }
}
