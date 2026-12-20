/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperTurtles;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftTurtle;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTurtle.class, remap = false)
public abstract class Paperentity_CraftTurtleMixin {

    private CraftTurtle self() {
        return (CraftTurtle) (Object) this;
    }

    public Location getHome() {
        return PaperTurtles.getHome(this.self());
    }

    public boolean isDigging() {
        return PaperTurtles.isDigging(this.self());
    }

    public boolean isGoingHome() {
        return PaperTurtles.isGoingHome(this.self());
    }

    public void setHasEgg(boolean arg0) {
        PaperTurtles.setHasEgg(this.self(), arg0);
    }

    public void setHome(Location arg0) {
        PaperTurtles.setHome(this.self(), arg0);
    }
}
