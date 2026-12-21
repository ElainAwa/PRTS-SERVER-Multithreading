/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import org.bukkit.craftbukkit.v.block.CraftBlockEntityState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaBlockState.class, remap = false)
public abstract class Paperinventory_CraftMetaBlockStateMixin {

    @Shadow
    private CraftBlockEntityState<?> blockEntityTag;

    public void clearBlockState() {
        this.blockEntityTag = null;
    }
}
