/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.scoreboard.DisplaySlot.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.scoreboard.DisplaySlot.class, remap = false)
public abstract class PaperDisplaySlotApiMixin {

    public java.lang.String getId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
