/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.inventory.InventoryType.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.inventory.InventoryType.class, remap = false)
public abstract class PaperInventoryTypeApiMixin {

    public net.kyori.adventure.text.Component defaultTitle() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
