/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.impl.CraftDecoratedPot.class, remap = false)
public abstract class Paperblock_impl_CraftDecoratedPotMixin {

    public boolean isCracked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCracked(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
