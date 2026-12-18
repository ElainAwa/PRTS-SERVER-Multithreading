/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftMushroomCow.class, remap = false)
public abstract class Paperentity_CraftMushroomCowMixin {

    public boolean addEffectToNextStew(io.papermc.paper.potion.SuspiciousEffectEntry arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List getStewEffects() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setStewEffects(java.util.List arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
