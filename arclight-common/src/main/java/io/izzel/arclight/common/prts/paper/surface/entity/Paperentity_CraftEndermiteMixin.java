/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftEndermite;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEndermite.class, remap = false)
public abstract class Paperentity_CraftEndermiteMixin {

    private CraftEndermite self() {
        return (CraftEndermite) (Object) this;
    }

    public int getLifetimeTicks() {
        return PaperMobHelpers.Endermites.getLifetimeTicks(this.self());
    }

    public void setLifetimeTicks(int arg0) {
        PaperMobHelpers.Endermites.setLifetimeTicks(this.self(), arg0);
    }
}
