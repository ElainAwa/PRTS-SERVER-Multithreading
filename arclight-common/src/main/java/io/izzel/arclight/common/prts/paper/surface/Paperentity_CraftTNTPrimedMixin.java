/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTNTPrimed.class, remap = false)
public abstract class Paperentity_CraftTNTPrimedMixin {

    public org.bukkit.block.data.BlockData getBlockData() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBlockData(org.bukkit.block.data.BlockData arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
