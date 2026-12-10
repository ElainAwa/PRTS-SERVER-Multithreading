/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.AreaEffectCloud.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.AreaEffectCloud.class, remap = false)
public interface PaperAreaEffectCloudApiMixin {

    public default java.util.UUID getOwnerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setOwnerUniqueId(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
