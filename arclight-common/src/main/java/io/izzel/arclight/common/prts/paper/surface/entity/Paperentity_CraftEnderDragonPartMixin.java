/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftEnderDragonPart;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEnderDragonPart.class, remap = false)
public abstract class Paperentity_CraftEnderDragonPartMixin {

    private CraftEnderDragonPart self() {
        return (CraftEnderDragonPart) (Object) this;
    }

    public void heal(double arg0, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason arg1) {
        PaperEntityMiscHelpers.EnderDragonParts.heal(this.self(), arg0, arg1);
    }
}
