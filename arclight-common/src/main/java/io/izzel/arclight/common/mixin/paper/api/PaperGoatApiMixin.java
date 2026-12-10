/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Goat.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Goat.class, remap = false)
public interface PaperGoatApiMixin {

    public default void ram(org.bukkit.entity.LivingEntity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
