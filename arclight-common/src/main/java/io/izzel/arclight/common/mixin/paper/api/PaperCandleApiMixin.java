/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.data.type.Candle.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.data.type.Candle.class, remap = false)
public interface PaperCandleApiMixin {

    public default int getMinimumCandles() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
