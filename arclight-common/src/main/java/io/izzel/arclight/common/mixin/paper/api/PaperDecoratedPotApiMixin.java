/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.data.type.DecoratedPot.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.data.type.DecoratedPot.class, remap = false)
public interface PaperDecoratedPotApiMixin {

    public default boolean isCracked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCracked(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
