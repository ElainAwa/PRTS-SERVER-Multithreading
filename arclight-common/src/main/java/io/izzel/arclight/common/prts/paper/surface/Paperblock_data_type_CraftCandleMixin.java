/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.data.type.CraftCandle.class, remap = false)
public abstract class Paperblock_data_type_CraftCandleMixin {

    public int getMinimumCandles() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
