/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftCat;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftCat.class, remap = false)
public abstract class Paperentity_CraftCatMixin {

    private CraftCat self() {
        return (CraftCat) (Object) this;
    }

    public boolean isHeadUp() {
        return PaperMobHelpers.Cats.isHeadUp(this.self());
    }

    public boolean isLyingDown() {
        return PaperMobHelpers.Cats.isLyingDown(this.self());
    }

    public void setHeadUp(boolean arg0) {
        PaperMobHelpers.Cats.setHeadUp(this.self(), arg0);
    }

    public void setLyingDown(boolean arg0) {
        PaperMobHelpers.Cats.setLyingDown(this.self(), arg0);
    }
}
