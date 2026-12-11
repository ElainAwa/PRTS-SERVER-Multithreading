/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.block.Action.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.block.Action.class, remap = false)
public abstract class PaperActionApiMixin {

    public boolean isLeftClick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isRightClick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
