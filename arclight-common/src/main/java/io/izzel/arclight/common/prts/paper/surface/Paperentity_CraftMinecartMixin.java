/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperMinecarts;
import org.bukkit.craftbukkit.v.entity.CraftMinecart;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftMinecart.class, remap = false)
public abstract class Paperentity_CraftMinecartMixin {

    private CraftMinecart self() {
        return (CraftMinecart) (Object) this;
    }

    public org.bukkit.Material getMinecartMaterial() {
        return PaperMinecarts.getMinecartMaterial(this.self());
    }
}
