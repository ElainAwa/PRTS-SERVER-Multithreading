/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Tadpole.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Tadpole.class, remap = false)
public interface PaperTadpoleApiMixin {

    public default void setAgeLock(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean getAgeLock() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
