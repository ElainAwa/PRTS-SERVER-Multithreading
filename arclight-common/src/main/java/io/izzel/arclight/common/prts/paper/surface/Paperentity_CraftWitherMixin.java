/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperWithers;
import org.bukkit.craftbukkit.v.entity.CraftWither;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftWither.class, remap = false)
public abstract class Paperentity_CraftWitherMixin {

    private CraftWither self() {
        return (CraftWither) (Object) this;
    }

    public boolean canTravelThroughPortals() {
        return PaperWithers.canTravelThroughPortals(this.self());
    }

    public void enterInvulnerabilityPhase() {
        PaperWithers.enterInvulnerabilityPhase(this.self());
    }

    public int getInvulnerableTicks() {
        return PaperWithers.getInvulnerableTicks(this.self());
    }

    public boolean isCharged() {
        return PaperWithers.isCharged(this.self());
    }

    public void setCanTravelThroughPortals(boolean arg0) {
        PaperWithers.setCanTravelThroughPortals(this.self(), arg0);
    }

    public void setInvulnerableTicks(int arg0) {
        PaperWithers.setInvulnerableTicks(this.self(), arg0);
    }
}
