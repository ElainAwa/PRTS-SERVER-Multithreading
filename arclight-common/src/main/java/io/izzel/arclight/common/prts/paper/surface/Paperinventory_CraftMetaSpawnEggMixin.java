/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaSpawnEgg.class, remap = false)
public abstract class Paperinventory_CraftMetaSpawnEggMixin {

    public org.bukkit.entity.EntityType getCustomSpawnedType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCustomSpawnedType(org.bukkit.entity.EntityType arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
