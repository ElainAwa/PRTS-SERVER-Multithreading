/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerItemMendEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerItemMendEvent.class, remap = false)
public abstract class PaperPlayerItemMendEventApiMixin {

    public java.util.function.IntUnaryOperator getDurabilityToXpOperation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDurabilityToXpOperation(java.util.function.IntUnaryOperator arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getConsumedExperience() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
