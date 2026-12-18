/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.GameEvent.class, remap = false)
public abstract class PaperGameEventMixin {

    public int getRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getVibrationLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
