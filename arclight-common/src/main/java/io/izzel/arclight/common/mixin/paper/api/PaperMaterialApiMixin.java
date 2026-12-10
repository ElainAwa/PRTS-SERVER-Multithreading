/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Material.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Material.class, remap = false)
public abstract class PaperMaterialApiMixin {

    public boolean isEmpty() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.inventory.ItemRarity getItemRarity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.google.common.collect.Multimap<org.bukkit.attribute.Attribute, org.bukkit.attribute.AttributeModifier> getItemAttributes(
            org.bukkit.inventory.EquipmentSlot arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCollidable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.google.common.collect.Multimap<org.bukkit.attribute.Attribute, org.bukkit.attribute.AttributeModifier> getDefaultAttributeModifiers(
            ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
