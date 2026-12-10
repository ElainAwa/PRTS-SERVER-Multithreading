/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.ItemRarity.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.ItemRarity.class, remap = false)
public abstract class PaperItemRarityApiMixin {

    public net.kyori.adventure.text.format.TextColor color() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
