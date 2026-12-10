/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.CreativeCategory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.CreativeCategory.class, remap = false)
public abstract class PaperCreativeCategoryApiMixin {

    public java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
