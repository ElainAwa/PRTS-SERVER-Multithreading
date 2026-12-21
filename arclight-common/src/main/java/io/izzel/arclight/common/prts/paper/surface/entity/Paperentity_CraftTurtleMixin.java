/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftTurtle;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTurtle.class, remap = false)
public abstract class Paperentity_CraftTurtleMixin {

    private CraftTurtle self() {
        return (CraftTurtle) (Object) this;
    }

    public Location getHome() {
        return PaperMobHelpers.Turtles.getHome(this.self());
    }

    public boolean isDigging() {
        return PaperMobHelpers.Turtles.isDigging(this.self());
    }

    public boolean isGoingHome() {
        return PaperMobHelpers.Turtles.isGoingHome(this.self());
    }

    public void setHasEgg(boolean arg0) {
        PaperMobHelpers.Turtles.setHasEgg(this.self(), arg0);
    }

    public void setHome(Location arg0) {
        PaperMobHelpers.Turtles.setHome(this.self(), arg0);
    }
}
