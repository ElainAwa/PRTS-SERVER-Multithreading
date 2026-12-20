/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperWardens;
import org.bukkit.craftbukkit.v.entity.CraftWarden;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftWarden.class, remap = false)
public abstract class Paperentity_CraftWardenMixin {

    private CraftWarden self() {
        return (CraftWarden) (Object) this;
    }

    public int getHighestAnger() {
        return PaperWardens.getHighestAnger(this.self());
    }
}
