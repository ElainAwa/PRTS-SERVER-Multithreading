/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftDolphin.class, remap = false)
public abstract class Paperentity_CraftDolphinMixin {

    public int getMoistness() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getTreasureLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasFish() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHasFish(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setMoistness(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTreasureLocation(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
