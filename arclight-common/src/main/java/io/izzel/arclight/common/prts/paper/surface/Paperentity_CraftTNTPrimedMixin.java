/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperPrimedTnt;
import org.bukkit.craftbukkit.v.entity.CraftTNTPrimed;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTNTPrimed.class, remap = false)
public abstract class Paperentity_CraftTNTPrimedMixin {

    private CraftTNTPrimed self() {
        return (CraftTNTPrimed) (Object) this;
    }

    public org.bukkit.block.data.BlockData getBlockData() {
        return PaperPrimedTnt.getBlockData(this.self());
    }

    public void setBlockData(org.bukkit.block.data.BlockData arg0) {
        PaperPrimedTnt.setBlockData(this.self(), arg0);
    }
}
