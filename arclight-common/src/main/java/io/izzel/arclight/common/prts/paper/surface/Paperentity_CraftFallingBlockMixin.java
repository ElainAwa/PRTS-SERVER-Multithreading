/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperFallingBlocks;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.v.entity.CraftFallingBlock;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFallingBlock.class, remap = false)
public abstract class Paperentity_CraftFallingBlockMixin {

    private CraftFallingBlock self() {
        return (CraftFallingBlock) (Object) this;
    }

    public boolean doesAutoExpire() {
        return PaperFallingBlocks.doesAutoExpire(this.self());
    }

    public BlockState getBlockState() {
        return PaperFallingBlocks.getBlockState(this.self());
    }

    public void setBlockData(BlockData arg0) {
        PaperFallingBlocks.setBlockData(this.self(), arg0);
    }

    public void setBlockState(BlockState arg0) {
        PaperFallingBlocks.setBlockState(this.self(), arg0);
    }

    public void shouldAutoExpire(boolean arg0) {
        PaperFallingBlocks.shouldAutoExpire(this.self(), arg0);
    }
}
