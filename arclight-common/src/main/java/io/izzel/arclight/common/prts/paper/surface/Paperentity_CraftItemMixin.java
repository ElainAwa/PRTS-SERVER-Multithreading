/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperItemEntities;
import org.bukkit.craftbukkit.v.entity.CraftItem;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftItem.class, remap = false)
public abstract class Paperentity_CraftItemMixin {

    private CraftItem self() {
        return (CraftItem) (Object) this;
    }

    public boolean canMobPickup() {
        return PaperItemEntities.canMobPickup(this.self());
    }

    public boolean canPlayerPickup() {
        return PaperItemEntities.canPlayerPickup(this.self());
    }

    public int getHealth() {
        return PaperItemEntities.getHealth(this.self());
    }

    public void setCanMobPickup(boolean arg0) {
        PaperItemEntities.setCanMobPickup(this.self(), arg0);
    }

    public void setCanPlayerPickup(boolean arg0) {
        PaperItemEntities.setCanPlayerPickup(this.self(), arg0);
    }

    public void setHealth(int arg0) {
        PaperItemEntities.setHealth(this.self(), arg0);
    }

    public void setWillAge(boolean arg0) {
        PaperItemEntities.setWillAge(this.self(), arg0);
    }

    public boolean willAge() {
        return PaperItemEntities.willAge(this.self());
    }
}
