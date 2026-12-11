/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.EquipmentSlot.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.EquipmentSlot.class, remap = false)
public abstract class PaperEquipmentSlotApiMixin {

    public boolean isHand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.EquipmentSlot getOppositeHand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isArmor() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
