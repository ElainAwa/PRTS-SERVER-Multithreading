/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.inventory.InventoryOpenEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.inventory.InventoryOpenEvent.class, remap = false)
public abstract class PaperInventoryOpenEventApiMixin {

    public net.kyori.adventure.text.Component titleOverride() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void titleOverride(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
