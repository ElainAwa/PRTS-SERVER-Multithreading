/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftAbstractArrow;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractArrow.class, remap = false)
public abstract class Paperentity_CraftAbstractArrowMixin {

    private CraftAbstractArrow self() {
        return (CraftAbstractArrow) (Object) this;
    }

    public org.bukkit.Sound getHitSound() {
        return PaperEntityMiscHelpers.Arrows.getHitSound(this.self());
    }

    public org.bukkit.inventory.ItemStack getItemStack() {
        return PaperEntityMiscHelpers.Arrows.getItemStack(this.self());
    }

    public int getLifetimeTicks() {
        return PaperEntityMiscHelpers.Arrows.getLifetimeTicks(this.self());
    }

    public void setHitSound(org.bukkit.Sound arg0) {
        PaperEntityMiscHelpers.Arrows.setHitSound(this.self(), arg0);
    }

    public void setItemStack(org.bukkit.inventory.ItemStack arg0) {
        PaperEntityMiscHelpers.Arrows.setItemStack(this.self(), arg0);
    }

    public void setLifetimeTicks(int arg0) {
        PaperEntityMiscHelpers.Arrows.setLifetimeTicks(this.self(), arg0);
    }

    public void setShooter(org.bukkit.projectiles.ProjectileSource arg0, boolean arg1) {
        PaperEntityMiscHelpers.Arrows.setShooter(this.self(), arg0, arg1);
    }
}
