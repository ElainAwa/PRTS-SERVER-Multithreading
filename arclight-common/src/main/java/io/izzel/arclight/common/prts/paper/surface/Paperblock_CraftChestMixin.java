/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperBlockContainers;
import org.bukkit.craftbukkit.v.block.CraftChest;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftChest.class, remap = false)
public abstract class Paperblock_CraftChestMixin {

    private CraftChest self() {
        return (CraftChest) (Object) this;
    }

    public boolean isBlocked() {
        return PaperBlockContainers.isChestBlocked(this.self());
    }

    public boolean isOpen() {
        return PaperBlockContainers.isChestOpen(this.self());
    }
}
