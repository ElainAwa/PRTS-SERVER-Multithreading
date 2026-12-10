/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Piglin.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Piglin.class, remap = false)
public interface PaperPiglinApiMixin {

    public default void setChargingCrossbow(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isChargingCrossbow() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setDancing(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setDancing(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isDancing() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
