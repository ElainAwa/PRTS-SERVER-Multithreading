/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.RecipeChoice.ExactChoice.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.RecipeChoice.ExactChoice.class, remap = false)
public abstract class PaperRecipeChoice_ExactChoiceApiMixin {

    public org.bukkit.inventory.RecipeChoice validate(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
