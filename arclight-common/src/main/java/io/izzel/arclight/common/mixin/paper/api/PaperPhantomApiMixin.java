/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Phantom.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Phantom.class, remap = false)
public interface PaperPhantomApiMixin {

    public default java.util.UUID getSpawningEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean shouldBurnInDay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setShouldBurnInDay(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location getAnchorLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setAnchorLocation(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
