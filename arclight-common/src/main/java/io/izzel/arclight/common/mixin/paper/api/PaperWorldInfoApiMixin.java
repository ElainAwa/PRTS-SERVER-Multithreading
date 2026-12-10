/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.generator.WorldInfo.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.generator.WorldInfo.class, remap = false)
public interface PaperWorldInfoApiMixin {

    public default org.bukkit.generator.BiomeProvider vanillaBiomeProvider() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
