/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Enderman.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Enderman.class, remap = false)
public interface PaperEndermanApiMixin {

    public default boolean teleportRandomly() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isScreaming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setScreaming(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasBeenStaredAt() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHasBeenStaredAt(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
