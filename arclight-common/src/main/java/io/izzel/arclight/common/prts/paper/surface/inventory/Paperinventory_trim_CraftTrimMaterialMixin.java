/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperSimpleApis;
import org.bukkit.craftbukkit.v.inventory.trim.CraftTrimMaterial;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.trim.CraftTrimMaterial.class, remap = false)
public abstract class Paperinventory_trim_CraftTrimMaterialMixin {

    public net.kyori.adventure.text.Component description() {
        return PaperSimpleApis.trimDescription((CraftTrimMaterial) (Object) this);
    }
}
