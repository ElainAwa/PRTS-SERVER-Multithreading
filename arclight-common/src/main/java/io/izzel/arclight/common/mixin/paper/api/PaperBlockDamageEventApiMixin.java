/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.block.BlockDamageEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.block.BlockDamageEvent.class, remap = false)
public abstract class PaperBlockDamageEventApiMixin {

    public org.bukkit.block.BlockFace getBlockFace() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
