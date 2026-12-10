/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.view.AnvilView.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.view.AnvilView.class, remap = false)
public interface PaperAnvilViewApiMixin {

    public default boolean bypassesEnchantmentLevelRestriction() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void bypassEnchantmentLevelRestriction(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
