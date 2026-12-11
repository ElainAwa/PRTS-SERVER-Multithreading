/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.MerchantRecipe.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.MerchantRecipe.class, remap = false)
public abstract class PaperMerchantRecipeApiMixin {

    public boolean shouldIgnoreDiscounts() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setIgnoreDiscounts(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
