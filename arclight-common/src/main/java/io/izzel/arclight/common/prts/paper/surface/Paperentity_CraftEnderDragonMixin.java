/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEnderDragon.class, remap = false)
public abstract class Paperentity_CraftEnderDragonMixin {

    public org.bukkit.Location getPodium() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPodium(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
