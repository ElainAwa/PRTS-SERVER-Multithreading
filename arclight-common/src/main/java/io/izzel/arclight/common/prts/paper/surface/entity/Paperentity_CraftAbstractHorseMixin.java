/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftAbstractHorse;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractHorse.class, remap = false)
public abstract class Paperentity_CraftAbstractHorseMixin {

    private CraftAbstractHorse self() {
        return (CraftAbstractHorse) (Object) this;
    }

    public java.util.UUID getOwnerUniqueId() {
        return this.self().getOwnerUUID();
    }

    public boolean isEating() {
        return PaperMobHelpers.Horses.isEating(this.self());
    }

    public boolean isEatingGrass() {
        return PaperMobHelpers.Horses.isEatingGrass(this.self());
    }

    public boolean isRearing() {
        return PaperMobHelpers.Horses.isRearing(this.self());
    }

    public void setEating(boolean arg0) {
        PaperMobHelpers.Horses.setEating(this.self(), arg0);
    }

    public void setEatingGrass(boolean arg0) {
        PaperMobHelpers.Horses.setEatingGrass(this.self(), arg0);
    }

    public void setRearing(boolean arg0) {
        PaperMobHelpers.Horses.setRearing(this.self(), arg0);
    }
}
