/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Endermite.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Endermite.class, remap = false)
public interface PaperEndermiteApiMixin {

    public default void setLifetimeTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getLifetimeTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
