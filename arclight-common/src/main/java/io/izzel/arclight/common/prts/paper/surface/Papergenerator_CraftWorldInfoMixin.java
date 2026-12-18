/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.generator.CraftWorldInfo.class, remap = false)
public abstract class Papergenerator_CraftWorldInfoMixin {

    public org.bukkit.generator.BiomeProvider vanillaBiomeProvider() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
