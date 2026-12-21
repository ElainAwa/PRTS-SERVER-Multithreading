/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftCreeper;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftCreeper.class, remap = false)
public abstract class Paperentity_CraftCreeperMixin {

    private CraftCreeper self() {
        return (CraftCreeper) (Object) this;
    }

    public boolean isIgnited() {
        return PaperMobHelpers.Creepers.isIgnited(this.self());
    }

    public void setIgnited(boolean arg0) {
        PaperMobHelpers.Creepers.setIgnited(this.self(), arg0);
    }
}
