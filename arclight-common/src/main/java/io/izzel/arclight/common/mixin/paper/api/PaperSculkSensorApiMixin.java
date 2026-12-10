/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.SculkSensor.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.SculkSensor.class, remap = false)
public interface PaperSculkSensorApiMixin {

    public default int getListenerRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setListenerRange(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
