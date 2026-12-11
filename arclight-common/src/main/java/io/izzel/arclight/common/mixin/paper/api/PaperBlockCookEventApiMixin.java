/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.block.BlockCookEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.block.BlockCookEvent.class, remap = false)
public abstract class PaperBlockCookEventApiMixin {

    public org.bukkit.inventory.CookingRecipe<?> getRecipe() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
