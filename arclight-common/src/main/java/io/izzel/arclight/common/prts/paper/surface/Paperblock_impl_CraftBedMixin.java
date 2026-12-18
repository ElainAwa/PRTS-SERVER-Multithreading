/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.impl.CraftBed.class, remap = false)
public abstract class Paperblock_impl_CraftBedMixin {

    public void setOccupied(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
