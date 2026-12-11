/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.BlockState.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.BlockState.class, remap = false)
public interface PaperBlockStateApiMixin {

    public default boolean isCollidable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.inventory.ItemStack> getDrops() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.inventory.ItemStack> getDrops(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.inventory.ItemStack> getDrops(
            org.bukkit.inventory.ItemStack arg0, org.bukkit.entity.Entity arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
