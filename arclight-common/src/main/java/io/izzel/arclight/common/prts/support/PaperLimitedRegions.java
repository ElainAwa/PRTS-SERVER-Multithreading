/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.level.LevelAccessorBridge;
import io.izzel.arclight.common.bridge.inject.InjectLevelBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.craftbukkit.v.block.CraftBlockEntityState;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.bukkit.craftbukkit.v.generator.CraftLimitedRegion;

public final class PaperLimitedRegions {

    private PaperLimitedRegions() {
    }

    public static void setBlockState(CraftLimitedRegion region, int x, int y, int z, BlockState state) {
        WorldGenLevel handle = region.getHandle();
        BlockPos pos = new BlockPos(x, y, z);
        CraftBlockData current = CraftBlockData.fromData(handle.getBlockState(pos));
        if (!state.getBlockData().matches(current)) {
            throw new IllegalArgumentException("BlockData does not match! Expected "
                + state.getBlockData().getAsString(false) + ", got " + current.getAsString(false));
        }
        BlockEntity blockEntity = handle.getBlockEntity(pos);
        blockEntity.loadWithComponents(((CraftBlockEntityState<?>) state).getSnapshotNBT(), handle.registryAccess());
    }

    public static void scheduleBlockUpdate(CraftLimitedRegion region, int x, int y, int z) {
        WorldGenLevel handle = region.getHandle();
        BlockPos position = new BlockPos(x, y, z);
        handle.scheduleTick(position, handle.getBlockState(position).getBlock(), 0);
    }

    public static void scheduleFluidUpdate(CraftLimitedRegion region, int x, int y, int z) {
        WorldGenLevel handle = region.getHandle();
        BlockPos position = new BlockPos(x, y, z);
        handle.scheduleTick(position, handle.getFluidState(position).getType(), 0);
    }

    public static World getWorld(CraftLimitedRegion region) {
        LevelAccessorBridge access = (LevelAccessorBridge) region.getHandle();
        return ((InjectLevelBridge) access.bridge$getMinecraftWorld()).bridge$getWorld();
    }
}
