/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import io.izzel.arclight.common.bridge.core.world.level.BaseSpawnerBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.SpawnData;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.block.CraftCreatureSpawner;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.inventory.ItemStack;

import java.util.Optional;

public final class PaperSpawners {

    private PaperSpawners() {
    }

    public static boolean isActivated(CraftCreatureSpawner spawner) {
        requirePlaced(spawner);
        return isActivated(blockSpawner(spawner), (Level) spawner.getWorldHandle(), spawner.getPosition());
    }

    public static void resetTimer(CraftCreatureSpawner spawner) {
        requirePlaced(spawner);
        resetTimer(blockSpawner(spawner), (Level) spawner.getWorldHandle(), spawner.getPosition());
    }

    public static void setSpawnedItem(CraftCreatureSpawner spawner, ItemStack itemStack) {
        Level level = spawner.isPlaced() ? (Level) spawner.getWorldHandle() : null;
        setSpawnedItem(blockSpawner(spawner), level, spawner.isPlaced() ? spawner.getPosition() : BlockPos.ZERO, itemStack);
    }

    public static boolean isActivated(BaseSpawner spawner, Level level, BlockPos pos) {
        return ((BaseSpawnerBridge) spawner).bridge$isNearPlayer(level, pos);
    }

    public static void resetTimer(BaseSpawner spawner, Level level, BlockPos pos) {
        ((BaseSpawnerBridge) spawner).bridge$delay(level, pos);
    }

    public static void setSpawnedItem(BaseSpawner spawner, Level level, BlockPos pos, ItemStack itemStack) {
        Preconditions.checkArgument(itemStack != null && !itemStack.getType().isAir(), "spawners cannot spawn air");
        net.minecraft.world.item.ItemStack item = CraftItemStack.asNMSCopy(itemStack);
        CompoundTag entity = new CompoundTag();
        entity.putString(Entity.ID_TAG, BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.ITEM).toString());
        entity.put("Item", item.save(registryAccess(level)));
        SpawnData current = ((BaseSpawnerBridge) spawner).bridge$getNextSpawnData();
        ((BaseSpawnerBridge) spawner).bridge$setNextSpawnData(
            level,
            pos,
            new SpawnData(entity, Optional.empty(), current == null ? Optional.empty() : current.equipment())
        );
    }

    private static void requirePlaced(CraftCreatureSpawner spawner) {
        Preconditions.checkState(spawner.isPlaced(), "The blockState must be placed to call this method");
    }

    private static BaseSpawner blockSpawner(CraftCreatureSpawner spawner) {
        SpawnerBlockEntity snapshot = (SpawnerBlockEntity) ((CraftBlockEntityStateBridge) spawner).bridge$getSnapshot();
        return snapshot.getSpawner();
    }

    private static net.minecraft.core.HolderLookup.Provider registryAccess(Level level) {
        if (level != null) {
            return level.registryAccess();
        }
        return ((CraftServer) Bukkit.getServer()).getServer().registryAccess();
    }
}
