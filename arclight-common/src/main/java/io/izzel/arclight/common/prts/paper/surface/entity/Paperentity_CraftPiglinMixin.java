/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftPiglin;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPiglin.class, remap = false)
public abstract class Paperentity_CraftPiglinMixin {

    private CraftPiglin self() {
        return (CraftPiglin) (Object) this;
    }

    public boolean isChargingCrossbow() {
        return PaperMobHelpers.Piglins.isChargingCrossbow(this.self());
    }

    public boolean isDancing() {
        return PaperMobHelpers.Piglins.isDancing(this.self());
    }

    public void setChargingCrossbow(boolean arg0) {
        PaperMobHelpers.Piglins.setChargingCrossbow(this.self(), arg0);
    }

    public void setDancing(long arg0) {
        PaperMobHelpers.Piglins.setDancing(this.self(), arg0);
    }

    public void setDancing(boolean arg0) {
        PaperMobHelpers.Piglins.setDancing(this.self(), arg0);
    }
}
