/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftGoat.class, remap = false)
public abstract class Paperentity_CraftGoatMixin {

    public void ram(org.bukkit.entity.LivingEntity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
