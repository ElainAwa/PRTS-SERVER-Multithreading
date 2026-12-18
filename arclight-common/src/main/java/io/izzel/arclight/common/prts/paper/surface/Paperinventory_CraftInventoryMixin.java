/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftInventory.class, remap = false)
public abstract class Paperinventory_CraftInventoryMixin {

    public int close() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.InventoryHolder getHolder(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.HashMap removeItemAnySlot(org.bukkit.inventory.ItemStack[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
