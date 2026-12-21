/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.bridge.bukkit.CraftMenuTypeBridge;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMenuType.class, remap = false)
public abstract class Paperinventory_CraftMenuTypeMixin {

    public org.bukkit.inventory.InventoryView create(
        org.bukkit.entity.HumanEntity arg0,
        net.kyori.adventure.text.Component arg1
    ) {
        return ((CraftMenuTypeBridge) (Object) this).bridge$create(arg0, arg1);
    }
}
