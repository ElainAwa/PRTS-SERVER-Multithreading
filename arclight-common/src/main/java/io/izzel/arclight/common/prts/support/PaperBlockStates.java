/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.level.block.state.BlockBehaviourBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.block.CraftBlockState;
import org.bukkit.craftbukkit.v.block.CraftBlockType;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;

import java.util.Collection;
import java.util.List;

public final class PaperBlockStates {

    private PaperBlockStates() {
    }

    public static boolean isCollidable(CraftBlockState state) {
        return ((BlockBehaviourBridge) state.getHandle().getBlock()).bridge$hasCollision();
    }

    public static Collection<org.bukkit.inventory.ItemStack> getDrops(
        CraftBlockState state,
        org.bukkit.inventory.ItemStack item,
        org.bukkit.entity.Entity entity
    ) {
        Preconditions.checkState(state.isPlaced(), "The blockState must be placed to call this method");
        BlockState data = state.getHandle();
        ServerLevel level = ((CraftWorld) state.getWorld()).getHandle();
        BlockPos position = state.getPosition();
        ItemStack nmsItem = CraftItemStack.asNMSCopy(item);
        if (item == null || !data.requiresCorrectToolForDrops() || nmsItem.isCorrectToolForDrops(data)) {
            Entity nmsEntity = entity == null ? null : ((CraftEntity) entity).getHandle();
            return Block.getDrops(data, level, position, level.getBlockEntity(position), nmsEntity, nmsItem)
                .stream()
                .map(CraftItemStack::asBukkitCopy)
                .toList();
        }
        return List.of();
    }

    public static boolean hasCollision(CraftBlockType<?> type) {
        return ((BlockBehaviourBridge) type.getHandle()).bridge$hasCollision();
    }
}
