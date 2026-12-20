/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperFireworks;
import org.bukkit.craftbukkit.v.entity.CraftFirework;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFirework.class, remap = false)
public abstract class Paperentity_CraftFireworkMixin {

    private CraftFirework self() {
        return (CraftFirework) (Object) this;
    }

    public org.bukkit.inventory.ItemStack getItem() {
        return PaperFireworks.getItem(this.self());
    }

    public java.util.UUID getSpawningEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getTicksFlown() {
        return PaperFireworks.getTicksFlown(this.self());
    }

    public int getTicksToDetonate() {
        return PaperFireworks.getTicksToDetonate(this.self());
    }

    public void setItem(org.bukkit.inventory.ItemStack arg0) {
        PaperFireworks.setItem(this.self(), arg0);
    }

    public void setTicksFlown(int arg0) {
        PaperFireworks.setTicksFlown(this.self(), arg0);
    }

    public void setTicksToDetonate(int arg0) {
        PaperFireworks.setTicksToDetonate(this.self(), arg0);
    }
}
