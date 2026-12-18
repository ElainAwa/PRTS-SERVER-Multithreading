/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftLightningStrike.class, remap = false)
public abstract class Paperentity_CraftLightningStrikeMixin {

    public org.bukkit.entity.Entity getCausingEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getFlashCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setFlashCount(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
