/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFirework.class, remap = false)
public abstract class Paperentity_CraftFireworkMixin {

    public org.bukkit.inventory.ItemStack getItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.UUID getSpawningEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getTicksFlown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getTicksToDetonate() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTicksFlown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTicksToDetonate(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
