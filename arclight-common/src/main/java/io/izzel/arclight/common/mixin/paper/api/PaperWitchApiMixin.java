/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Witch.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Witch.class, remap = false)
public interface PaperWitchApiMixin {

    public default int getPotionUseTimeLeft() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPotionUseTimeLeft(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getDrinkingPotion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setDrinkingPotion(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
