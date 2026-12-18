/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTurtle.class, remap = false)
public abstract class Paperentity_CraftTurtleMixin {

    public org.bukkit.Location getHome() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isDigging() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isGoingHome() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHasEgg(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHome(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
