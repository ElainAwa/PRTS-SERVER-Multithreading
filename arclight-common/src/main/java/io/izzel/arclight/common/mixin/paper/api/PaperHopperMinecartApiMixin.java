/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.minecart.HopperMinecart.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.minecart.HopperMinecart.class, remap = false)
public interface PaperHopperMinecartApiMixin {

    public default int getPickupCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPickupCooldown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
