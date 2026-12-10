/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Slime.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Slime.class, remap = false)
public interface PaperSlimeApiMixin {

    public default boolean canWander() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setWander(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
