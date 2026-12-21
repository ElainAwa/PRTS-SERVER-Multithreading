/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockContainers;
import org.bukkit.craftbukkit.v.block.CraftEnderChest;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftEnderChest.class, remap = false)
public abstract class Paperblock_CraftEnderChestMixin {

    private CraftEnderChest self() {
        return (CraftEnderChest) (Object) this;
    }

    public boolean isBlocked() {
        return PaperBlockContainers.isEnderChestBlocked(this.self());
    }

    public boolean isOpen() {
        return PaperBlockContainers.isEnderChestOpen(this.self());
    }
}
