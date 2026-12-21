/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperLightningStrikes;
import org.bukkit.craftbukkit.v.entity.CraftLightningStrike;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftLightningStrike.class, remap = false)
public abstract class Paperentity_CraftLightningStrikeMixin {

    private CraftLightningStrike self() {
        return (CraftLightningStrike) (Object) this;
    }

    public org.bukkit.entity.Entity getCausingEntity() {
        return PaperLightningStrikes.getCausingEntity(this.self());
    }

    public int getFlashCount() {
        return PaperLightningStrikes.getFlashCount(this.self());
    }

    public void setFlashCount(int arg0) {
        PaperLightningStrikes.setFlashCount(this.self(), arg0);
    }
}
