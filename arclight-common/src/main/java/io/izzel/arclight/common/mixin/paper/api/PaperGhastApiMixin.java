/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Ghast.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Ghast.class, remap = false)
public interface PaperGhastApiMixin {

    public default int getExplosionPower() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setExplosionPower(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
