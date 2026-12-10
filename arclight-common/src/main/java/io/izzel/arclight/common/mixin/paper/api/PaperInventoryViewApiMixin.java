/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.InventoryView.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.InventoryView.class, remap = false)
public interface PaperInventoryViewApiMixin {

    public default net.kyori.adventure.text.Component title() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
