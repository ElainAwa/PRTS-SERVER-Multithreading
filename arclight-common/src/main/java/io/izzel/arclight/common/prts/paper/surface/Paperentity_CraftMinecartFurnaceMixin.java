/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftMinecartFurnace.class, remap = false)
public abstract class Paperentity_CraftMinecartFurnaceMixin {

    public double getPushX() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getPushZ() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPushX(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPushZ(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
