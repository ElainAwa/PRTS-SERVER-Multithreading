/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.potion.PotionBrewer.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.potion.PotionBrewer.class, remap = false)
public interface PaperPotionBrewerApiMixin {

    public default void addPotionMix(io.papermc.paper.potion.PotionMix arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void removePotionMix(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void resetPotionMixes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
