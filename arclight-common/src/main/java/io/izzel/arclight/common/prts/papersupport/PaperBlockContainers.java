/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.ContainerOpenersCounterBridge;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.HopperBlockEntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.ShulkerBoxBlockEntityBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoubleBlockCombiner;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.craftbukkit.v.block.CraftBarrel;
import org.bukkit.craftbukkit.v.block.CraftBlockEntityState;
import org.bukkit.craftbukkit.v.block.CraftChest;
import org.bukkit.craftbukkit.v.block.CraftEnderChest;
import org.bukkit.craftbukkit.v.block.CraftHopper;
import org.bukkit.craftbukkit.v.block.CraftShulkerBox;

public final class PaperBlockContainers {

    private PaperBlockContainers() {
    }

    public static int getTransferCooldown(CraftHopper hopper) {
        HopperBlockEntity snapshot = (HopperBlockEntity) snapshot(hopper);
        return ((HopperBlockEntityBridge) snapshot).bridge$getCooldownTime();
    }

    public static void setTransferCooldown(CraftHopper hopper, int cooldown) {
        Preconditions.checkArgument(cooldown >= 0, "Transfer cooldown cannot be negative (" + cooldown + ")");
        HopperBlockEntity snapshot = (HopperBlockEntity) snapshot(hopper);
        snapshot.setCooldown(cooldown);
    }

    public static boolean isChestOpen(CraftChest chest) {
        ChestBlockEntity tile = (ChestBlockEntity) tile(chest);
        return ((ContainerOpenersCounterBridge) tile.openersCounter).bridge$isOpened();
    }

    public static boolean isChestBlocked(CraftChest chest) {
        if (!chest.isPlaced()) {
            return false;
        }
        LevelAccessor world = chest.getWorldHandle();
        BlockPos position = chest.getPosition();
        BlockState data = chest.getHandle();
        if (ChestBlock.isChestBlockedAt(world, position)) {
            return true;
        }
        if (ChestBlock.getBlockType(data) == DoubleBlockCombiner.BlockType.SINGLE) {
            return false;
        }
        Direction direction = ChestBlock.getConnectedDirection(data);
        BlockPos neighbourPos = position.relative(direction);
        BlockState neighbour = world.getBlockState(neighbourPos);
        return neighbour.is(data.getBlock())
            && ChestBlock.getBlockType(neighbour) != DoubleBlockCombiner.BlockType.SINGLE
            && ChestBlock.getConnectedDirection(neighbour) == direction.getOpposite()
            && ChestBlock.isChestBlockedAt(world, neighbourPos);
    }

    public static boolean isEnderChestOpen(CraftEnderChest chest) {
        EnderChestBlockEntity tile = (EnderChestBlockEntity) tile(chest);
        return ((ContainerOpenersCounterBridge) tile.openersCounter).bridge$isOpened();
    }

    public static boolean isEnderChestBlocked(CraftEnderChest chest) {
        if (!chest.isPlaced()) {
            return false;
        }
        LevelAccessor world = chest.getWorldHandle();
        BlockPos above = chest.getPosition().above();
        return world.getBlockState(above).isRedstoneConductor(world, above);
    }

    public static boolean isBarrelOpen(CraftBarrel barrel) {
        BarrelBlockEntity tile = (BarrelBlockEntity) tile(barrel);
        return ((ContainerOpenersCounterBridge) tile.openersCounter).bridge$isOpened();
    }

    public static boolean isShulkerOpen(CraftShulkerBox shulker) {
        ShulkerBoxBlockEntity tile = (ShulkerBoxBlockEntity) tile(shulker);
        return ((ShulkerBoxBlockEntityBridge) tile).bridge$isOpened();
    }

    private static net.minecraft.world.level.block.entity.BlockEntity snapshot(CraftBlockEntityState<?> state) {
        return ((CraftBlockEntityStateBridge) state).bridge$getSnapshot();
    }

    private static net.minecraft.world.level.block.entity.BlockEntity tile(CraftBlockEntityState<?> state) {
        return ((CraftBlockEntityStateBridge) state).bridge$getTileEntity();
    }
}
