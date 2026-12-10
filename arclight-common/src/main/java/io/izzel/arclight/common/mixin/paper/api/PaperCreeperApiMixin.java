/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Creeper.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Creeper.class, remap = false)
public interface PaperCreeperApiMixin {

    public default void setIgnited(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isIgnited() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
