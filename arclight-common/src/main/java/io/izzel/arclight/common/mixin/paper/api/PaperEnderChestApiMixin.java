/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.EnderChest.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.EnderChest.class, remap = false)
public interface PaperEnderChestApiMixin {

    public default boolean isBlocked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
