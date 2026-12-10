/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.block.BlockPhysicsEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.block.BlockPhysicsEvent.class, remap = false)
public abstract class PaperBlockPhysicsEventApiMixin {

    public org.bukkit.block.data.BlockData getChangedBlockData() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
