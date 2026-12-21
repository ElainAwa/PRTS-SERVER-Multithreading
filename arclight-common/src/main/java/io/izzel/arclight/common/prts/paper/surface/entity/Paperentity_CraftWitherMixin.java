/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftWither;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftWither.class, remap = false)
public abstract class Paperentity_CraftWitherMixin {

    private CraftWither self() {
        return (CraftWither) (Object) this;
    }

    public boolean canTravelThroughPortals() {
        return PaperMobHelpers.Withers.canTravelThroughPortals(this.self());
    }

    public void enterInvulnerabilityPhase() {
        PaperMobHelpers.Withers.enterInvulnerabilityPhase(this.self());
    }

    public int getInvulnerableTicks() {
        return PaperMobHelpers.Withers.getInvulnerableTicks(this.self());
    }

    public boolean isCharged() {
        return PaperMobHelpers.Withers.isCharged(this.self());
    }

    public void setCanTravelThroughPortals(boolean arg0) {
        PaperMobHelpers.Withers.setCanTravelThroughPortals(this.self(), arg0);
    }

    public void setInvulnerableTicks(int arg0) {
        PaperMobHelpers.Withers.setInvulnerableTicks(this.self(), arg0);
    }
}
