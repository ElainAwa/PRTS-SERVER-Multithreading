/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperPotionEffectTypes;
import org.bukkit.potion.PotionEffectType;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.potion.PotionEffectType.class, remap = false)
public abstract class Paperpotion_PotionEffectTypeMixin {

    private PotionEffectType self() {
        return (PotionEffectType) (Object) this;
    }

    public double getAttributeModifierAmount(org.bukkit.attribute.Attribute arg0, int arg1) {
        return PaperPotionEffectTypes.getAttributeModifierAmount(this.self(), arg0, arg1);
    }

    public java.util.Map getEffectAttributes() {
        return PaperPotionEffectTypes.getEffectAttributes(this.self());
    }

    public org.bukkit.potion.PotionEffectType.Category getEffectCategory() {
        return PaperPotionEffectTypes.getEffectCategory(this.self());
    }
}
