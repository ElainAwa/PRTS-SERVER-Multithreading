/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlocks;
import org.bukkit.craftbukkit.v.block.CraftBlock;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftBlock.class, remap = false)
public abstract class Paperblock_CraftBlockMixin {

    private CraftBlock self() {
        return (CraftBlock) (Object) this;
    }

    public boolean breakNaturally(org.bukkit.inventory.ItemStack arg0, boolean arg1, boolean arg2) {
        return PaperBlocks.breakNaturally(this.self(), arg0, arg1, arg2);
    }

    public boolean breakNaturally(boolean arg0, boolean arg1) {
        return PaperBlocks.breakNaturally(this.self(), arg0, arg1);
    }

    public void fluidTick() {
        PaperBlocks.fluidTick(this.self());
    }

    public org.bukkit.SoundGroup getBlockSoundGroup() {
        return PaperBlocks.blockSoundGroup(this.self());
    }

    public org.bukkit.block.Biome getComputedBiome() {
        return PaperBlocks.computedBiome(this.self());
    }

    public com.destroystokyo.paper.block.BlockSoundGroup getSoundGroup() {
        return PaperBlocks.soundGroup(this.self());
    }

    public org.bukkit.block.BlockState getState(boolean arg0) {
        return PaperBlocks.state(this.self(), arg0);
    }

    public boolean isBuildable() {
        return PaperBlocks.isBuildable(this.self());
    }

    public boolean isBurnable() {
        return PaperBlocks.isBurnable(this.self());
    }

    public boolean isCollidable() {
        return PaperBlocks.isCollidable(this.self());
    }

    public boolean isReplaceable() {
        return PaperBlocks.isReplaceable(this.self());
    }

    public boolean isSolid() {
        return PaperBlocks.isSolid(this.self());
    }

    public boolean isValidTool(org.bukkit.inventory.ItemStack arg0) {
        return PaperBlocks.isValidTool(this.self(), arg0);
    }

    public void randomTick() {
        PaperBlocks.randomTick(this.self());
    }

    public void tick() {
        PaperBlocks.tick(this.self());
    }
}
