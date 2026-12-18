/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPolarBear.class, remap = false)
public abstract class Paperentity_CraftPolarBearMixin {

    public boolean isStanding() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setStanding(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
