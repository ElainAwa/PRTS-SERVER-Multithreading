/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftGhast.class, remap = false)
public abstract class Paperentity_CraftGhastMixin {

    public int getExplosionPower() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setExplosionPower(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
