/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.LightningStrike.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.LightningStrike.class, remap = false)
public interface PaperLightningStrikeApiMixin {

    public default int getFlashCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setFlashCount(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity getCausingEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
