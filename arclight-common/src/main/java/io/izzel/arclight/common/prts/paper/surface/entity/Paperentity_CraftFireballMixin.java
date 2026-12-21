/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftFireball;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFireball.class, remap = false)
public abstract class Paperentity_CraftFireballMixin {

    private CraftFireball self() {
        return (CraftFireball) (Object) this;
    }

    public org.bukkit.util.Vector getPower() {
        return PaperEntityMiscHelpers.Fireballs.getPower(this.self());
    }

    public void setPower(org.bukkit.util.Vector arg0) {
        PaperEntityMiscHelpers.Fireballs.setPower(this.self(), arg0);
    }
}
