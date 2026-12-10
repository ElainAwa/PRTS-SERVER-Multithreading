/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.DoubleChest.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.DoubleChest.class, remap = false)
public abstract class PaperDoubleChestApiMixin {

    public org.bukkit.inventory.InventoryHolder getLeftSide(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.InventoryHolder getRightSide(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
