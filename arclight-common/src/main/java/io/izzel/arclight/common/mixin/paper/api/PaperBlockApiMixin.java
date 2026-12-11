/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.Block.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.Block.class, remap = false)
public interface PaperBlockApiMixin {

    public default long getBlockKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isValidTool(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.BlockState getState(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.Biome getComputedBiome() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isBuildable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isBurnable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isReplaceable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isSolid() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isCollidable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean breakNaturally(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean breakNaturally(boolean arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean breakNaturally(org.bukkit.inventory.ItemStack arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean breakNaturally(org.bukkit.inventory.ItemStack arg0, boolean arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void tick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void fluidTick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void randomTick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.block.BlockSoundGroup getSoundGroup() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.SoundGroup getBlockSoundGroup() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getTranslationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getDestroySpeed(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getDestroySpeed(org.bukkit.inventory.ItemStack arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
