/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftThrownPotion;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftThrownPotion.class, remap = false)
public abstract class Paperentity_CraftThrownPotionMixin {

    private CraftThrownPotion self() {
        return (CraftThrownPotion) (Object) this;
    }

    public org.bukkit.inventory.meta.PotionMeta getPotionMeta() {
        return PaperEntityMiscHelpers.ThrownPotions.getPotionMeta(this.self());
    }

    public void setPotionMeta(org.bukkit.inventory.meta.PotionMeta arg0) {
        PaperEntityMiscHelpers.ThrownPotions.setPotionMeta(this.self(), arg0);
    }

    public void splash() {
        PaperEntityMiscHelpers.ThrownPotions.splash(this.self());
    }
}
