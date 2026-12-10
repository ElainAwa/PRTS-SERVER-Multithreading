/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.view.EnchantmentView.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.view.EnchantmentView.class, remap = false)
public interface PaperEnchantmentViewApiMixin {

    public default void setEnchantmentSeed(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
