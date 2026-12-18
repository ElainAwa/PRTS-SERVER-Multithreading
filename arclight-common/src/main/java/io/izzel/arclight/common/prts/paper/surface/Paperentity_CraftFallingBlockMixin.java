/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFallingBlock.class, remap = false)
public abstract class Paperentity_CraftFallingBlockMixin {

    public boolean doesAutoExpire() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.BlockState getBlockState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBlockData(org.bukkit.block.data.BlockData arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBlockState(org.bukkit.block.BlockState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void shouldAutoExpire(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
