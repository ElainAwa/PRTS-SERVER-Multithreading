/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.potion.PotionEffectType.class, remap = false)
public abstract class Paperpotion_PotionEffectTypeMixin {

    public double getAttributeModifierAmount(org.bukkit.attribute.Attribute arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Map getEffectAttributes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffectType$Category getEffectCategory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
