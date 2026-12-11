/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.enchantment.EnchantItemEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.enchantment.EnchantItemEvent.class, remap = false)
public abstract class PaperEnchantItemEventApiMixin {

    public void setItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
