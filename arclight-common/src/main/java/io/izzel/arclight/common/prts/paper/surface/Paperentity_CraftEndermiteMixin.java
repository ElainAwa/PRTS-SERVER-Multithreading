/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEndermite.class, remap = false)
public abstract class Paperentity_CraftEndermiteMixin {

    public int getLifetimeTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLifetimeTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
