/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBlockState.class, remap = false)
public abstract class Paperblock_CraftBlockStateMixin {

    public java.util.Collection getDrops(org.bukkit.inventory.ItemStack arg0, org.bukkit.entity.Entity arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCollidable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
