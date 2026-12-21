/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftLightningStrike;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftLightningStrike.class, remap = false)
public abstract class Paperentity_CraftLightningStrikeMixin {

    private CraftLightningStrike self() {
        return (CraftLightningStrike) (Object) this;
    }

    public org.bukkit.entity.Entity getCausingEntity() {
        return PaperEntityMiscHelpers.LightningStrikes.getCausingEntity(this.self());
    }

    public int getFlashCount() {
        return PaperEntityMiscHelpers.LightningStrikes.getFlashCount(this.self());
    }

    public void setFlashCount(int arg0) {
        PaperEntityMiscHelpers.LightningStrikes.setFlashCount(this.self(), arg0);
    }
}
