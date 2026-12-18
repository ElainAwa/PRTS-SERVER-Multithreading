/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftInventoryPlayer.class, remap = false)
public abstract class Paperinventory_CraftInventoryPlayerMixin {

    public float getDropChance(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDropChance(org.bukkit.inventory.EquipmentSlot arg0, float arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
