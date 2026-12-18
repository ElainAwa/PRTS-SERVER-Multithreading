/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftBat.class, remap = false)
public abstract class Paperentity_CraftBatMixin {

    public org.bukkit.Location getTargetLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTargetLocation(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
