/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftSculkCatalyst.class, remap = false)
public abstract class Paperblock_CraftSculkCatalystMixin {

    public void bloom(io.papermc.paper.math.Position arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
