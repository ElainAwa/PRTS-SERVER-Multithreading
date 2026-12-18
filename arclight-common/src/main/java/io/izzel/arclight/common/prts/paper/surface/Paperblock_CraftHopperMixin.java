/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftHopper.class, remap = false)
public abstract class Paperblock_CraftHopperMixin {

    public int getTransferCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTransferCooldown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
