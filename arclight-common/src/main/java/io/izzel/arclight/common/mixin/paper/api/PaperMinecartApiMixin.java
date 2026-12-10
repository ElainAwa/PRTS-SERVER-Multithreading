/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Minecart.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Minecart.class, remap = false)
public interface PaperMinecartApiMixin {

    public default org.bukkit.Material getMinecartMaterial() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
