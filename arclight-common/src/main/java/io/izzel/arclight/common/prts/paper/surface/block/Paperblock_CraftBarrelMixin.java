/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockContainers;
import org.bukkit.craftbukkit.v.block.CraftBarrel;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBarrel.class, remap = false)
public abstract class Paperblock_CraftBarrelMixin {

    private CraftBarrel self() {
        return (CraftBarrel) (Object) this;
    }

    public boolean isOpen() {
        return PaperBlockContainers.isBarrelOpen(this.self());
    }
}
