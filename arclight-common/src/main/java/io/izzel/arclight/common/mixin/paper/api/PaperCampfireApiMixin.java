/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.Campfire.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.Campfire.class, remap = false)
public interface PaperCampfireApiMixin {

    public default void stopCooking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void startCooking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean stopCooking(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean startCooking(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isCookingDisabled(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
