/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperThrownPotions;
import org.bukkit.craftbukkit.v.entity.CraftThrownPotion;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftThrownPotion.class, remap = false)
public abstract class Paperentity_CraftThrownPotionMixin {

    private CraftThrownPotion self() {
        return (CraftThrownPotion) (Object) this;
    }

    public org.bukkit.inventory.meta.PotionMeta getPotionMeta() {
        return PaperThrownPotions.getPotionMeta(this.self());
    }

    public void setPotionMeta(org.bukkit.inventory.meta.PotionMeta arg0) {
        PaperThrownPotions.setPotionMeta(this.self(), arg0);
    }

    public void splash() {
        PaperThrownPotions.splash(this.self());
    }
}
