/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftPhantom;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPhantom.class, remap = false)
public abstract class Paperentity_CraftPhantomMixin {

    private CraftPhantom self() {
        return (CraftPhantom) (Object) this;
    }

    public Location getAnchorLocation() {
        return PaperMobHelpers.Phantoms.getAnchorLocation(this.self());
    }

    public java.util.UUID getSpawningEntity() {
        return PaperMobHelpers.Phantoms.getSpawningEntity(this.self());
    }

    public void setAnchorLocation(Location arg0) {
        PaperMobHelpers.Phantoms.setAnchorLocation(this.self(), arg0);
    }

    public void setShouldBurnInDay(boolean arg0) {
        PaperMobHelpers.Phantoms.setShouldBurnInDay(this.self(), arg0);
    }

    public boolean shouldBurnInDay() {
        return PaperMobHelpers.Phantoms.shouldBurnInDay(this.self());
    }
}
