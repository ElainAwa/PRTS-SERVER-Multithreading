/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.EnderDragon.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.EnderDragon.class, remap = false)
public interface PaperEnderDragonApiMixin {

    public default org.bukkit.Location getPodium() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPodium(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
