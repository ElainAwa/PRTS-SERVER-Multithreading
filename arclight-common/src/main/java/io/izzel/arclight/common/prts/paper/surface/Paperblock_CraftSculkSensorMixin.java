/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftSculkSensor.class, remap = false)
public abstract class Paperblock_CraftSculkSensorMixin {

    public int getListenerRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setListenerRange(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
