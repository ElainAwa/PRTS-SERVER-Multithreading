/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftItem;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftItem.class, remap = false)
public abstract class Paperentity_CraftItemMixin {

    private CraftItem self() {
        return (CraftItem) (Object) this;
    }

    public boolean canMobPickup() {
        return PaperEntityMiscHelpers.ItemEntities.canMobPickup(this.self());
    }

    public boolean canPlayerPickup() {
        return PaperEntityMiscHelpers.ItemEntities.canPlayerPickup(this.self());
    }

    public int getHealth() {
        return PaperEntityMiscHelpers.ItemEntities.getHealth(this.self());
    }

    public void setCanMobPickup(boolean arg0) {
        PaperEntityMiscHelpers.ItemEntities.setCanMobPickup(this.self(), arg0);
    }

    public void setCanPlayerPickup(boolean arg0) {
        PaperEntityMiscHelpers.ItemEntities.setCanPlayerPickup(this.self(), arg0);
    }

    public void setHealth(int arg0) {
        PaperEntityMiscHelpers.ItemEntities.setHealth(this.self(), arg0);
    }

    public void setWillAge(boolean arg0) {
        PaperEntityMiscHelpers.ItemEntities.setWillAge(this.self(), arg0);
    }

    public boolean willAge() {
        return PaperEntityMiscHelpers.ItemEntities.willAge(this.self());
    }
}
