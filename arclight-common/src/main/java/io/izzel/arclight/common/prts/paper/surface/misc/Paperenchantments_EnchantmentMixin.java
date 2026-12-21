/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperEnchantments;
import org.bukkit.enchantments.Enchantment;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.enchantments.Enchantment.class, remap = false)
public abstract class Paperenchantments_EnchantmentMixin {

    private Enchantment self() {
        return (Enchantment) (Object) this;
    }

    public net.kyori.adventure.text.Component description() {
        return PaperEnchantments.description(this.self());
    }

    public net.kyori.adventure.text.Component displayName(int arg0) {
        return PaperEnchantments.displayName(this.self(), arg0);
    }

    public java.util.Set getActiveSlotGroups() {
        return PaperEnchantments.getActiveSlotGroups(this.self());
    }

    public int getAnvilCost() {
        return PaperEnchantments.getAnvilCost(this.self());
    }

    public float getDamageIncrease(int arg0, org.bukkit.entity.EntityCategory arg1) {
        throw new UnsupportedOperationException(
            "Enchantments are based on complex effect maps since 1.21, cannot compute a simple damage increase"
        );
    }

    public float getDamageIncrease(int arg0, org.bukkit.entity.EntityType arg1) {
        throw new UnsupportedOperationException(
            "Enchantments are based on complex effect maps since 1.21, cannot compute a simple damage increase"
        );
    }

    public io.papermc.paper.registry.set.RegistryKeySet getExclusiveWith() {
        return PaperEnchantments.getExclusiveWith(this.self());
    }

    public int getMaxModifiedCost(int arg0) {
        return PaperEnchantments.getMaxModifiedCost(this.self(), arg0);
    }

    public int getMinModifiedCost(int arg0) {
        return PaperEnchantments.getMinModifiedCost(this.self(), arg0);
    }

    public io.papermc.paper.registry.set.RegistryKeySet getPrimaryItems() {
        return PaperEnchantments.getPrimaryItems(this.self());
    }

    public io.papermc.paper.enchantments.EnchantmentRarity getRarity() {
        throw new UnsupportedOperationException("Enchantments don't have a rarity anymore in 1.20.5+.");
    }

    public io.papermc.paper.registry.set.RegistryKeySet getSupportedItems() {
        return PaperEnchantments.getSupportedItems(this.self());
    }

    public int getWeight() {
        return PaperEnchantments.getWeight(this.self());
    }

    public boolean isDiscoverable() {
        return PaperEnchantments.isDiscoverable(this.self());
    }

    public boolean isTradeable() {
        return PaperEnchantments.isTradeable(this.self());
    }

    public java.lang.String translationKey() {
        return PaperEnchantments.translationKey(this.self());
    }
}
