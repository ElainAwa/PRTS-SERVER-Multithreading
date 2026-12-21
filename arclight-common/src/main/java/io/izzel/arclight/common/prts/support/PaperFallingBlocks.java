/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.bukkit.CraftEntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.item.FallingBlockEntityBridge;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.craftbukkit.v.block.CraftBlockEntityState;
import org.bukkit.craftbukkit.v.block.CraftBlockStates;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.bukkit.craftbukkit.v.entity.CraftFallingBlock;

public final class PaperFallingBlocks {

    private PaperFallingBlocks() {
    }

    public static void setBlockData(CraftFallingBlock fallingBlock, BlockData blockData) {
        Preconditions.checkArgument(blockData != null, "blockData");
        FallingBlockEntityBridge bridge = (FallingBlockEntityBridge) fallingBlock.getHandle();
        BlockState oldState = bridge.bridge$getBlockState();
        BlockState newState = ((CraftBlockData) blockData).getState();
        bridge.bridge$setBlockState(newState);
        bridge.bridge$setBlockData(null);
        if (oldState != newState) {
            ((CraftEntityBridge) fallingBlock).bridge$update();
        }
    }

    public static org.bukkit.block.BlockState getBlockState(CraftFallingBlock fallingBlock) {
        FallingBlockEntityBridge bridge = (FallingBlockEntityBridge) fallingBlock.getHandle();
        return CraftBlockStates.getBlockState(bridge.bridge$getBlockState(), bridge.bridge$getBlockData());
    }

    public static void setBlockState(CraftFallingBlock fallingBlock, org.bukkit.block.BlockState blockState) {
        Preconditions.checkArgument(blockState != null, "blockState");
        setBlockData(fallingBlock, blockState.getBlockData());
        if (blockState instanceof CraftBlockEntityState<?> tileEntity) {
            ((FallingBlockEntityBridge) fallingBlock.getHandle()).bridge$setBlockData(tileEntity.getSnapshotNBT());
        }
    }

    public static boolean doesAutoExpire(CraftFallingBlock fallingBlock) {
        return ((FallingBlockEntityBridge) fallingBlock.getHandle()).bridge$doesAutoExpire();
    }

    public static void shouldAutoExpire(CraftFallingBlock fallingBlock, boolean autoExpire) {
        ((FallingBlockEntityBridge) fallingBlock.getHandle()).bridge$setAutoExpire(autoExpire);
    }
}
