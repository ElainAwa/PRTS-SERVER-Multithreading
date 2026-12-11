/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.data.type.Bed.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.data.type.Bed.class, remap = false)
public interface Paperorg_bukkit_block_data_type_BedApiMixin {

    public default void setOccupied(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
