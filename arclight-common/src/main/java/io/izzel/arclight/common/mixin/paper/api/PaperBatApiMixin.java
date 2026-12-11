/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Bat.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Bat.class, remap = false)
public interface PaperBatApiMixin {

    public default org.bukkit.Location getTargetLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTargetLocation(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
