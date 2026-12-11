/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Chicken.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Chicken.class, remap = false)
public interface PaperChickenApiMixin {

    public default boolean isChickenJockey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setIsChickenJockey(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getEggLayTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setEggLayTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
