/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.impl.CraftLayeredCauldron.class, remap = false)
public abstract class Paperblock_impl_CraftLayeredCauldronMixin {

    public int getMinimumLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
