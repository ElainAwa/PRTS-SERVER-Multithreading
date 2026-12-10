/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.Hopper.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.Hopper.class, remap = false)
public interface PaperHopperApiMixin {

    public default void setTransferCooldown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getTransferCooldown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
