/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPiglin.class, remap = false)
public abstract class Paperentity_CraftPiglinMixin {

    public boolean isChargingCrossbow() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isDancing() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setChargingCrossbow(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDancing(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDancing(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
