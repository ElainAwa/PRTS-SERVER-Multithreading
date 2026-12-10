/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.MenuType.Typed.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.MenuType.Typed.class, remap = false)
public interface PaperMenuType_TypedApiMixin<V extends org.bukkit.inventory.InventoryView> {

    public default V create(org.bukkit.entity.HumanEntity arg0, net.kyori.adventure.text.Component arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
