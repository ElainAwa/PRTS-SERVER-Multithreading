/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.ItemType.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.ItemType.class, remap = false)
public interface PaperItemTypeApiMixin {

    public default com.google.common.collect.Multimap<org.bukkit.attribute.Attribute, org.bukkit.attribute.AttributeModifier> getDefaultAttributeModifiers(
            ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getTranslationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemRarity getItemRarity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
