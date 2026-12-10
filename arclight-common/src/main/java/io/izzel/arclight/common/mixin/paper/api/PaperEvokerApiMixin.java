/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Evoker.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Evoker.class, remap = false)
public interface PaperEvokerApiMixin {

    public default org.bukkit.entity.Sheep getWololoTarget() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setWololoTarget(org.bukkit.entity.Sheep arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
