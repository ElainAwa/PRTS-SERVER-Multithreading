/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEnderDragonPart.class, remap = false)
public abstract class Paperentity_CraftEnderDragonPartMixin {

    public void heal(double arg0, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
