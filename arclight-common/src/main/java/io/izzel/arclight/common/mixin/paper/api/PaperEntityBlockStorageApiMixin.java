/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.EntityBlockStorage.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.EntityBlockStorage.class, remap = false)
public interface PaperEntityBlockStorageApiMixin<T extends org.bukkit.entity.Entity> {

    public default void clearEntities() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
