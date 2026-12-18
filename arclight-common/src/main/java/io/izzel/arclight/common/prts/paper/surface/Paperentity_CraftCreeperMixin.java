/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftCreeper.class, remap = false)
public abstract class Paperentity_CraftCreeperMixin {

    public boolean isIgnited() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setIgnited(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
