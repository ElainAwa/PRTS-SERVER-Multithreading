/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftChest.class, remap = false)
public abstract class Paperblock_CraftChestMixin {

    public boolean isBlocked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isOpen() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
