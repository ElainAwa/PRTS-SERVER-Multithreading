/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBlock.class, remap = false)
public abstract class Paperblock_CraftBlockMixin {

    public boolean breakNaturally(org.bukkit.inventory.ItemStack arg0, boolean arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean breakNaturally(boolean arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void fluidTick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.SoundGroup getBlockSoundGroup() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Biome getComputedBiome() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.block.BlockSoundGroup getSoundGroup() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.BlockState getState(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isBuildable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isBurnable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCollidable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isReplaceable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isSolid() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isValidTool(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void randomTick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void tick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
