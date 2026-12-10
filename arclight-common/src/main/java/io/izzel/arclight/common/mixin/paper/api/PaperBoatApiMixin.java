/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Boat.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Boat.class, remap = false)
public interface PaperBoatApiMixin {

    public default org.bukkit.Material getBoatMaterial() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
