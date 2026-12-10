/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.BlockType.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.BlockType.class, remap = false)
public interface PaperBlockTypeApiMixin {

    public default java.lang.String getTranslationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasCollision() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
