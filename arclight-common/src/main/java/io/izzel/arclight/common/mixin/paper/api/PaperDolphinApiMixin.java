/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Dolphin.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Dolphin.class, remap = false)
public interface PaperDolphinApiMixin {

    public default int getMoistness() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setMoistness(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHasFish(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasFish() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location getTreasureLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTreasureLocation(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
