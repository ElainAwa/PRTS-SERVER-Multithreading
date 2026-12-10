/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.inventory.PrepareAnvilEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.inventory.PrepareAnvilEvent.class, remap = false)
public abstract class PaperPrepareAnvilEventApiMixin {

    public void setResult(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
