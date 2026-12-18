/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFireball.class, remap = false)
public abstract class Paperentity_CraftFireballMixin {

    public org.bukkit.util.Vector getPower() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPower(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
