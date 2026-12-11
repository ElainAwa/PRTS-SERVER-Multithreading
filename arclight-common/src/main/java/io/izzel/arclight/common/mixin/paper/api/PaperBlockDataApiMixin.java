/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.data.BlockData.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.data.BlockData.class, remap = false)
public interface PaperBlockDataApiMixin {

    public default org.bukkit.util.VoxelShape getCollisionShape(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getDestroySpeed(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getDestroySpeed(org.bukkit.inventory.ItemStack arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isRandomlyTicked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
