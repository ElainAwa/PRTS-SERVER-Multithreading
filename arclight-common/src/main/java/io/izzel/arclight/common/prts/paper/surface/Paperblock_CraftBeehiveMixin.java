/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBeehive.class, remap = false)
public abstract class Paperblock_CraftBeehiveMixin {

    public void clearEntities() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
