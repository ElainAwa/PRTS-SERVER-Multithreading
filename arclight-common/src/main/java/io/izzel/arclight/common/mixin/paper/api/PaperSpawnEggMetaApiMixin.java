/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.meta.SpawnEggMeta.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.meta.SpawnEggMeta.class, remap = false)
public interface PaperSpawnEggMetaApiMixin {

    public default org.bukkit.entity.EntityType getCustomSpawnedType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCustomSpawnedType(org.bukkit.entity.EntityType arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
