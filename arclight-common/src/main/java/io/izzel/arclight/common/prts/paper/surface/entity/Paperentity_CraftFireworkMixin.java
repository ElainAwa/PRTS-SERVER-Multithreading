/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftFirework;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFirework.class, remap = false)
public abstract class Paperentity_CraftFireworkMixin {

    private CraftFirework self() {
        return (CraftFirework) (Object) this;
    }

    public org.bukkit.inventory.ItemStack getItem() {
        return PaperEntityMiscHelpers.Fireworks.getItem(this.self());
    }

    public java.util.UUID getSpawningEntity() {
        return PaperEntityMiscHelpers.Fireworks.getSpawningEntity(this.self());
    }

    public int getTicksFlown() {
        return PaperEntityMiscHelpers.Fireworks.getTicksFlown(this.self());
    }

    public int getTicksToDetonate() {
        return PaperEntityMiscHelpers.Fireworks.getTicksToDetonate(this.self());
    }

    public void setItem(org.bukkit.inventory.ItemStack arg0) {
        PaperEntityMiscHelpers.Fireworks.setItem(this.self(), arg0);
    }

    public void setTicksFlown(int arg0) {
        PaperEntityMiscHelpers.Fireworks.setTicksFlown(this.self(), arg0);
    }

    public void setTicksToDetonate(int arg0) {
        PaperEntityMiscHelpers.Fireworks.setTicksToDetonate(this.self(), arg0);
    }
}
