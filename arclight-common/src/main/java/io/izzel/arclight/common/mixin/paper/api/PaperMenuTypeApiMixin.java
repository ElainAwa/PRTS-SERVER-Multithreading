/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.MenuType.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.MenuType.class, remap = false)
public interface PaperMenuTypeApiMixin {

    public default org.bukkit.inventory.InventoryView create(
            org.bukkit.entity.HumanEntity arg0, net.kyori.adventure.text.Component arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
