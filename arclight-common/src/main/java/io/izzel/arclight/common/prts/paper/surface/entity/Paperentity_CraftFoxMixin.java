/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftFox;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFox.class, remap = false)
public abstract class Paperentity_CraftFoxMixin {

    private CraftFox self() {
        return (CraftFox) (Object) this;
    }

    public boolean isDefending() {
        return PaperMobHelpers.Foxes.isDefending(this.self());
    }

    public boolean isInterested() {
        return PaperMobHelpers.Foxes.isInterested(this.self());
    }

    public boolean isLeaping() {
        return PaperMobHelpers.Foxes.isLeaping(this.self());
    }

    public void setDefending(boolean arg0) {
        PaperMobHelpers.Foxes.setDefending(this.self(), arg0);
    }

    public void setFaceplanted(boolean arg0) {
        PaperMobHelpers.Foxes.setFaceplanted(this.self(), arg0);
    }

    public void setInterested(boolean arg0) {
        PaperMobHelpers.Foxes.setInterested(this.self(), arg0);
    }

    public void setLeaping(boolean arg0) {
        PaperMobHelpers.Foxes.setLeaping(this.self(), arg0);
    }
}
