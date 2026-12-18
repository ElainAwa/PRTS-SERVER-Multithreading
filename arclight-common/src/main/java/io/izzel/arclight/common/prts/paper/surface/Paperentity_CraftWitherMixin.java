/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftWither.class, remap = false)
public abstract class Paperentity_CraftWitherMixin {

    public boolean canTravelThroughPortals() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void enterInvulnerabilityPhase() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getInvulnerableTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCharged() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCanTravelThroughPortals(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setInvulnerableTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
