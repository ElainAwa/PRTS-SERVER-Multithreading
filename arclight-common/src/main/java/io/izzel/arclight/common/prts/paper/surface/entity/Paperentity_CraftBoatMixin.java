/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftBoat;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftBoat.class, remap = false)
public abstract class Paperentity_CraftBoatMixin {

    private CraftBoat self() {
        return (CraftBoat) (Object) this;
    }

    public org.bukkit.Material getBoatMaterial() {
        return PaperEntityMiscHelpers.Boats.getBoatMaterial(this.self());
    }
}
