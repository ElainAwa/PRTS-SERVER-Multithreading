/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.inventory.InventoryCloseEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.inventory.InventoryCloseEvent.class, remap = false)
public abstract class PaperInventoryCloseEventApiMixin {

    public org.bukkit.event.inventory.InventoryCloseEvent.Reason getReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
