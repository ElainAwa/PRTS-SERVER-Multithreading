/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftWitch.class, remap = false)
public abstract class Paperentity_CraftWitchMixin {

    public org.bukkit.inventory.ItemStack getDrinkingPotion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getPotionUseTimeLeft() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDrinkingPotion(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPotionUseTimeLeft(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
