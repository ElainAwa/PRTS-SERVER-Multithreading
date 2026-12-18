/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.impl.CraftMangroveLeaves.class, remap = false)
public abstract class Paperblock_impl_CraftMangroveLeavesMixin {

    public int getMaximumDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMinimumDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
