/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.ThrownPotion.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.ThrownPotion.class, remap = false)
public interface PaperThrownPotionApiMixin {

    public default org.bukkit.inventory.meta.PotionMeta getPotionMeta() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPotionMeta(org.bukkit.inventory.meta.PotionMeta arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void splash() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
