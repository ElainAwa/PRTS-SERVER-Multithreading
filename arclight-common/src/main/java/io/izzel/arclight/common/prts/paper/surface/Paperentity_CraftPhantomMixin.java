/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperPhantoms;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftPhantom;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPhantom.class, remap = false)
public abstract class Paperentity_CraftPhantomMixin {

    private CraftPhantom self() {
        return (CraftPhantom) (Object) this;
    }

    public Location getAnchorLocation() {
        return PaperPhantoms.getAnchorLocation(this.self());
    }

    public java.util.UUID getSpawningEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setAnchorLocation(Location arg0) {
        PaperPhantoms.setAnchorLocation(this.self(), arg0);
    }

    public void setShouldBurnInDay(boolean arg0) {
        PaperPhantoms.setShouldBurnInDay(this.self(), arg0);
    }

    public boolean shouldBurnInDay() {
        return PaperPhantoms.shouldBurnInDay(this.self());
    }
}
