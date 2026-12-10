/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.meta.BlockStateMeta.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.meta.BlockStateMeta.class, remap = false)
public interface PaperBlockStateMetaApiMixin {

    public default void clearBlockState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
