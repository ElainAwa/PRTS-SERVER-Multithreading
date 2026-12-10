/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Fox.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Fox.class, remap = false)
public interface PaperFoxApiMixin {

    public default void setInterested(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInterested() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLeaping(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isLeaping() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setDefending(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isDefending() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setFaceplanted(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
