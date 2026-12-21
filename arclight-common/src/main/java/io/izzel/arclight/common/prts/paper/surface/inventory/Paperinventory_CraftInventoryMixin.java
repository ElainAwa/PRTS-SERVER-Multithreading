/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperInventories;
import org.bukkit.craftbukkit.v.inventory.CraftInventory;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftInventory.class, remap = false)
public abstract class Paperinventory_CraftInventoryMixin {

    private CraftInventory self() {
        return (CraftInventory) (Object) this;
    }

    public int close() {
        return PaperInventories.close(this.self());
    }

    public org.bukkit.inventory.InventoryHolder getHolder(boolean arg0) {
        return this.self().getHolder();
    }

    public java.util.HashMap removeItemAnySlot(org.bukkit.inventory.ItemStack[] arg0) {
        return PaperInventories.removeItemAnySlot(this.self(), arg0);
    }
}
