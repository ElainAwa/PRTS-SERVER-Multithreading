/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Cat.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Cat.class, remap = false)
public interface PaperCatApiMixin {

    public default void setLyingDown(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isLyingDown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHeadUp(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isHeadUp() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
