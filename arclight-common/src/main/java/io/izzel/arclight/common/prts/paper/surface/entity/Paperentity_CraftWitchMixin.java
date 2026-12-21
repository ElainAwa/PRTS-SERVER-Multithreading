/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftWitch;
import org.bukkit.inventory.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftWitch.class, remap = false)
public abstract class Paperentity_CraftWitchMixin {

    private CraftWitch self() {
        return (CraftWitch) (Object) this;
    }

    public ItemStack getDrinkingPotion() {
        return PaperMobHelpers.Witches.getDrinkingPotion(this.self());
    }

    public int getPotionUseTimeLeft() {
        return PaperMobHelpers.Witches.getPotionUseTimeLeft(this.self());
    }

    public void setDrinkingPotion(ItemStack arg0) {
        PaperMobHelpers.Witches.setDrinkingPotion(this.self(), arg0);
    }

    public void setPotionUseTimeLeft(int arg0) {
        PaperMobHelpers.Witches.setPotionUseTimeLeft(this.self(), arg0);
    }
}
