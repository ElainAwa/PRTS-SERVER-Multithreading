/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperSimpleApis;
import org.bukkit.craftbukkit.v.inventory.CraftInventoryFurnace;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftInventoryFurnace.class, remap = false)
public abstract class Paperinventory_CraftInventoryFurnaceMixin {

    private CraftInventoryFurnace self() {
        return (CraftInventoryFurnace) (Object) this;
    }

    public boolean canSmelt(org.bukkit.inventory.ItemStack arg0) {
        return PaperSimpleApis.canSmelt(this.self(), arg0);
    }

    public boolean isFuel(org.bukkit.inventory.ItemStack arg0) {
        return PaperSimpleApis.isFuel(arg0);
    }
}
