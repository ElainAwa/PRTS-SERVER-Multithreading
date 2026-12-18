/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPhantom.class, remap = false)
public abstract class Paperentity_CraftPhantomMixin {

    public org.bukkit.Location getAnchorLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.UUID getSpawningEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setAnchorLocation(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShouldBurnInDay(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldBurnInDay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
