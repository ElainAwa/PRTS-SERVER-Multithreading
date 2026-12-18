/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.impl.CraftLeaves.class, remap = false)
public abstract class Paperblock_impl_CraftLeavesMixin {

    public int getMaximumDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMinimumDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
