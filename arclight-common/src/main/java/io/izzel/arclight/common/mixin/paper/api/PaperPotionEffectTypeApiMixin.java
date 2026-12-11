/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.potion.PotionEffectType.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.potion.PotionEffectType.class, remap = false)
public abstract class PaperPotionEffectTypeApiMixin {

    public java.util.Map<org.bukkit.attribute.Attribute, org.bukkit.attribute.AttributeModifier> getEffectAttributes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getAttributeModifierAmount(org.bukkit.attribute.Attribute arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffectType.Category getEffectCategory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
