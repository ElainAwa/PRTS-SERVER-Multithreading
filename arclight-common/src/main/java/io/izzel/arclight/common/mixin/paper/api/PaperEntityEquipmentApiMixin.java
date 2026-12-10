/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.EntityEquipment.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.EntityEquipment.class, remap = false)
public interface PaperEntityEquipmentApiMixin {

    public default float getDropChance(org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setDropChance(org.bukkit.inventory.EquipmentSlot arg0, float arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
