/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperSimpleApis;
import org.bukkit.craftbukkit.v.inventory.CraftEntityEquipment;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftEntityEquipment.class, remap = false)
public abstract class Paperinventory_CraftEntityEquipmentMixin {

    private CraftEntityEquipment self() {
        return (CraftEntityEquipment) (Object) this;
    }

    public float getDropChance(org.bukkit.inventory.EquipmentSlot arg0) {
        return PaperSimpleApis.entityDropChance(this.self(), arg0);
    }

    public void setDropChance(org.bukkit.inventory.EquipmentSlot arg0, float arg1) {
        PaperSimpleApis.entityDropChance(this.self(), arg0, arg1);
    }
}
