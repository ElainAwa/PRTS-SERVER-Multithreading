/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockContainers;
import org.bukkit.craftbukkit.v.block.CraftShulkerBox;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftShulkerBox.class, remap = false)
public abstract class Paperblock_CraftShulkerBoxMixin {

    private CraftShulkerBox self() {
        return (CraftShulkerBox) (Object) this;
    }

    public boolean isOpen() {
        return PaperBlockContainers.isShulkerOpen(this.self());
    }
}
