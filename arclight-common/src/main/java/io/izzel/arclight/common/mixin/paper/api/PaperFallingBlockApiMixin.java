/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.FallingBlock.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.FallingBlock.class, remap = false)
public interface PaperFallingBlockApiMixin {

    public default void setBlockData(org.bukkit.block.data.BlockData arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.BlockState getBlockState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBlockState(org.bukkit.block.BlockState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location getSourceLoc() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean doesAutoExpire() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void shouldAutoExpire(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
