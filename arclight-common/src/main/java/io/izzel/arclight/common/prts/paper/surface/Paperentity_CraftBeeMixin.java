/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftBee.class, remap = false)
public abstract class Paperentity_CraftBeeMixin {

    public int getCropsGrownSincePollination() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.util.TriState getRollingOverride() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getTicksSincePollination() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isRolling() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCropsGrownSincePollination(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRollingOverride(net.kyori.adventure.util.TriState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTicksSincePollination(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
