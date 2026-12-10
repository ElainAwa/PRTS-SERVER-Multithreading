/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.potion.PotionEffectTypeWrapper.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.potion.PotionEffectTypeWrapper.class, remap = false)
public abstract class PaperPotionEffectTypeWrapperApiMixin {

    public boolean isInstant() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Color getColor() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.NamespacedKey getKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Map<org.bukkit.attribute.Attribute, org.bukkit.attribute.AttributeModifier> getEffectAttributes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getAttributeModifierAmount(org.bukkit.attribute.Attribute arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffectType.Category getEffectCategory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
