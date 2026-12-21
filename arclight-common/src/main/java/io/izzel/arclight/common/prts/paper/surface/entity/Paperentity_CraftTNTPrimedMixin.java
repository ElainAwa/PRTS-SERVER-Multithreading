/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftTNTPrimed;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTNTPrimed.class, remap = false)
public abstract class Paperentity_CraftTNTPrimedMixin {

    private CraftTNTPrimed self() {
        return (CraftTNTPrimed) (Object) this;
    }

    public org.bukkit.block.data.BlockData getBlockData() {
        return PaperEntityMiscHelpers.PrimedTnt.getBlockData(this.self());
    }

    public void setBlockData(org.bukkit.block.data.BlockData arg0) {
        PaperEntityMiscHelpers.PrimedTnt.setBlockData(this.self(), arg0);
    }
}
