/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.SmithingRecipe.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.SmithingRecipe.class, remap = false)
public abstract class PaperSmithingRecipeApiMixin {

    public boolean willCopyNbt() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean willCopyDataComponents() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
