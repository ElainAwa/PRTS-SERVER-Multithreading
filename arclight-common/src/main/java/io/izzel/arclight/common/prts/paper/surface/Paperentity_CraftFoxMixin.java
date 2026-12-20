/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperFoxes;
import org.bukkit.craftbukkit.v.entity.CraftFox;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFox.class, remap = false)
public abstract class Paperentity_CraftFoxMixin {

    private CraftFox self() {
        return (CraftFox) (Object) this;
    }

    public boolean isDefending() {
        return PaperFoxes.isDefending(this.self());
    }

    public boolean isInterested() {
        return PaperFoxes.isInterested(this.self());
    }

    public boolean isLeaping() {
        return PaperFoxes.isLeaping(this.self());
    }

    public void setDefending(boolean arg0) {
        PaperFoxes.setDefending(this.self(), arg0);
    }

    public void setFaceplanted(boolean arg0) {
        PaperFoxes.setFaceplanted(this.self(), arg0);
    }

    public void setInterested(boolean arg0) {
        PaperFoxes.setInterested(this.self(), arg0);
    }

    public void setLeaping(boolean arg0) {
        PaperFoxes.setLeaping(this.self(), arg0);
    }
}
