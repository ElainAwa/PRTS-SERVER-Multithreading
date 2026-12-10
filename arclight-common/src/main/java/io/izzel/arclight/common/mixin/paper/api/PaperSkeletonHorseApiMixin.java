/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.SkeletonHorse.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.SkeletonHorse.class, remap = false)
public interface PaperSkeletonHorseApiMixin {

    public default boolean isTrap() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTrap(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
