/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBeacon.class, remap = false)
public abstract class Paperblock_CraftBeaconMixin {

    public net.kyori.adventure.text.Component customName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void customName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getEffectRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void resetEffectRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setEffectRange(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
