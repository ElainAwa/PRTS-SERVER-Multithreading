/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.trim.CraftTrimMaterial.class, remap = false)
public abstract class Paperinventory_trim_CraftTrimMaterialMixin {

    public net.kyori.adventure.text.Component description() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
