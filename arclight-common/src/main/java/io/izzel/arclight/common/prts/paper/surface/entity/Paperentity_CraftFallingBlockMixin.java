/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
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
        return PaperEntityMiscHelpers.FallingBlocks.doesAutoExpire(this.self());
    }

    public BlockState getBlockState() {
        return PaperEntityMiscHelpers.FallingBlocks.getBlockState(this.self());
    }

    public void setBlockData(BlockData arg0) {
        PaperEntityMiscHelpers.FallingBlocks.setBlockData(this.self(), arg0);
    }

    public void setBlockState(BlockState arg0) {
        PaperEntityMiscHelpers.FallingBlocks.setBlockState(this.self(), arg0);
    }

    public void shouldAutoExpire(boolean arg0) {
        PaperEntityMiscHelpers.FallingBlocks.shouldAutoExpire(this.self(), arg0);
    }
}
