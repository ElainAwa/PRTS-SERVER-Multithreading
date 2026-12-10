/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.data.Levelled.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.data.Levelled.class, remap = false)
public interface PaperLevelledApiMixin {

    public default int getMinimumLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
