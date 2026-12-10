/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Fireball.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Fireball.class, remap = false)
public interface PaperFireballApiMixin {

    public default void setPower(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.util.Vector getPower() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
