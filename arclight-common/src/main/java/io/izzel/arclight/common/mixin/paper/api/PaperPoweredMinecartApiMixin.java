/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.minecart.PoweredMinecart.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.minecart.PoweredMinecart.class, remap = false)
public interface PaperPoweredMinecartApiMixin {

    public default double getPushX() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default double getPushZ() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPushX(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPushZ(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
