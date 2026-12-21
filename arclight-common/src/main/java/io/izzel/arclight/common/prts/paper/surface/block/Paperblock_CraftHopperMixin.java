/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockContainers;
import org.bukkit.craftbukkit.v.block.CraftHopper;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftHopper.class, remap = false)
public abstract class Paperblock_CraftHopperMixin {

    private CraftHopper self() {
        return (CraftHopper) (Object) this;
    }

    public int getTransferCooldown() {
        return PaperBlockContainers.getTransferCooldown(this.self());
    }

    public void setTransferCooldown(int arg0) {
        PaperBlockContainers.setTransferCooldown(this.self(), arg0);
    }
}
