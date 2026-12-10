/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.meta.CompassMeta.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.meta.CompassMeta.class, remap = false)
public interface PaperCompassMetaApiMixin {

    public default boolean isLodestoneCompass() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void clearLodestone() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
