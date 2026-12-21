/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperArrows;
import org.bukkit.craftbukkit.v.entity.CraftAbstractArrow;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractArrow.class, remap = false)
public abstract class Paperentity_CraftAbstractArrowMixin {

    private CraftAbstractArrow self() {
        return (CraftAbstractArrow) (Object) this;
    }

    public org.bukkit.Sound getHitSound() {
        return PaperArrows.getHitSound(this.self());
    }

    public org.bukkit.inventory.ItemStack getItemStack() {
        return PaperArrows.getItemStack(this.self());
    }

    public int getLifetimeTicks() {
        return PaperArrows.getLifetimeTicks(this.self());
    }

    public void setHitSound(org.bukkit.Sound arg0) {
        PaperArrows.setHitSound(this.self(), arg0);
    }

    public void setItemStack(org.bukkit.inventory.ItemStack arg0) {
        PaperArrows.setItemStack(this.self(), arg0);
    }

    public void setLifetimeTicks(int arg0) {
        PaperArrows.setLifetimeTicks(this.self(), arg0);
    }

    public void setShooter(org.bukkit.projectiles.ProjectileSource arg0, boolean arg1) {
        PaperArrows.setShooter(this.self(), arg0, arg1);
    }
}
