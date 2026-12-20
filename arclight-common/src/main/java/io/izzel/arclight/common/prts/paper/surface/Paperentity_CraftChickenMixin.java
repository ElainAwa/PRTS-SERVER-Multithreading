/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperChickens;
import org.bukkit.craftbukkit.v.entity.CraftChicken;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftChicken.class, remap = false)
public abstract class Paperentity_CraftChickenMixin {

    private CraftChicken self() {
        return (CraftChicken) (Object) this;
    }

    public int getEggLayTime() {
        return PaperChickens.getEggLayTime(this.self());
    }

    public boolean isChickenJockey() {
        return PaperChickens.isChickenJockey(this.self());
    }

    public void setEggLayTime(int arg0) {
        PaperChickens.setEggLayTime(this.self(), arg0);
    }

    public void setIsChickenJockey(boolean arg0) {
        PaperChickens.setIsChickenJockey(this.self(), arg0);
    }
}
