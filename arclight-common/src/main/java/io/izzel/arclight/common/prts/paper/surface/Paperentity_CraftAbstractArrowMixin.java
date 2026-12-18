/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractArrow.class, remap = false)
public abstract class Paperentity_CraftAbstractArrowMixin {

    public org.bukkit.Sound getHitSound() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getItemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getLifetimeTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHitSound(org.bukkit.Sound arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setItemStack(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLifetimeTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShooter(org.bukkit.projectiles.ProjectileSource arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
