/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftMinecartFurnace;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftMinecartFurnace.class, remap = false)
public abstract class Paperentity_CraftMinecartFurnaceMixin {

    private CraftMinecartFurnace self() {
        return (CraftMinecartFurnace) (Object) this;
    }

    public double getPushX() {
        return PaperEntityMiscHelpers.MinecartFurnaces.getPushX(this.self());
    }

    public double getPushZ() {
        return PaperEntityMiscHelpers.MinecartFurnaces.getPushZ(this.self());
    }

    public void setPushX(double arg0) {
        PaperEntityMiscHelpers.MinecartFurnaces.setPushX(this.self(), arg0);
    }

    public void setPushZ(double arg0) {
        PaperEntityMiscHelpers.MinecartFurnaces.setPushZ(this.self(), arg0);
    }
}
