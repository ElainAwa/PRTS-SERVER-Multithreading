/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.Beacon.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.Beacon.class, remap = false)
public interface PaperBeaconApiMixin {

    public default double getEffectRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setEffectRange(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void resetEffectRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
