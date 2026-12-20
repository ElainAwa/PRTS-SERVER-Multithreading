/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperPiglins;
import org.bukkit.craftbukkit.v.entity.CraftPiglin;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPiglin.class, remap = false)
public abstract class Paperentity_CraftPiglinMixin {

    private CraftPiglin self() {
        return (CraftPiglin) (Object) this;
    }

    public boolean isChargingCrossbow() {
        return PaperPiglins.isChargingCrossbow(this.self());
    }

    public boolean isDancing() {
        return PaperPiglins.isDancing(this.self());
    }

    public void setChargingCrossbow(boolean arg0) {
        PaperPiglins.setChargingCrossbow(this.self(), arg0);
    }

    public void setDancing(long arg0) {
        PaperPiglins.setDancing(this.self(), arg0);
    }

    public void setDancing(boolean arg0) {
        PaperPiglins.setDancing(this.self(), arg0);
    }
}
