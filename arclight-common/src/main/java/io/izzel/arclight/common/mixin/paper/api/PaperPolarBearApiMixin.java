/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.PolarBear.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.PolarBear.class, remap = false)
public interface PaperPolarBearApiMixin {

    public default boolean isStanding() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setStanding(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
