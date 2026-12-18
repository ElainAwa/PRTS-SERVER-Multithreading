/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractHorse.class, remap = false)
public abstract class Paperentity_CraftAbstractHorseMixin {

    public java.util.UUID getOwnerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isEating() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isEatingGrass() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isRearing() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setEating(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setEatingGrass(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRearing(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
