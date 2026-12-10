/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.enchantments.EnchantmentWrapper.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.enchantments.EnchantmentWrapper.class, remap = false)
public abstract class PaperEnchantmentWrapperApiMixin {

    public net.kyori.adventure.text.Component displayName(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isTradeable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isDiscoverable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMinModifiedCost(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMaxModifiedCost(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.enchantments.EnchantmentRarity getRarity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getDamageIncrease(int arg0, org.bukkit.entity.EntityCategory arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<org.bukkit.inventory.EquipmentSlot> getActiveSlots() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
