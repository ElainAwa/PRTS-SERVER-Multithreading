/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.GameEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.GameEvent.class, remap = false)
public abstract class PaperGameEventApiMixin {

    public int getRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getVibrationLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
