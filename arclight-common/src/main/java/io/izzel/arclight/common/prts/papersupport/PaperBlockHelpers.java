/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.level.LevelAccessorBridge;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.BrewingStandBlockEntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.CampfireBlockEntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.SculkSensorBlockEntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.block.state.BlockBehaviourBridge;
import io.izzel.arclight.common.bridge.inject.InjectLevelBridge;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;
import org.bukkit.World;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.block.CraftBlockEntityState;
import org.bukkit.craftbukkit.v.block.CraftBlockState;
import org.bukkit.craftbukkit.v.block.CraftBlockType;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.generator.CraftLimitedRegion;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.inventory.view.CraftBrewingStandView;

/** Paper API compatibility helpers for block states and tile-backed blocks. */
public final class PaperBlockHelpers {

    private PaperBlockHelpers() {
    }

    public static final class BlockStates {

        private BlockStates() {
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
            net.minecraft.world.level.block.state.BlockState data = state.getHandle();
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

    public static final class BrewingStands {

        private BrewingStands() {
        }

        public static int getRecipeBrewTime(BrewingStandBlockEntity snapshot) {
            return ((BrewingStandBlockEntityBridge) snapshot).bridge$getRecipeBrewTime();
        }

        public static void setRecipeBrewTime(BrewingStandBlockEntity snapshot, int recipeBrewTime) {
            Preconditions.checkArgument(recipeBrewTime > 0, "recipeBrewTime must be positive");
            ((BrewingStandBlockEntityBridge) snapshot).bridge$setRecipeBrewTime(recipeBrewTime);
        }

        public static int getRecipeBrewTime(CraftBrewingStandView view) {
            BrewingStandBlockEntity stand = stand(view);
            return stand == null ? 400 : getRecipeBrewTime(stand);
        }

        public static void setRecipeBrewTime(CraftBrewingStandView view, int recipeBrewTime) {
            BrewingStandBlockEntity stand = stand(view);
            Preconditions.checkState(stand != null, "Recipe brew time requires a brewing stand block");
            setRecipeBrewTime(stand, recipeBrewTime);
        }

        private static BrewingStandBlockEntity stand(CraftBrewingStandView view) {
            var container = view.getHandle().slots.get(3).container;
            return container instanceof BrewingStandBlockEntity brewingStand ? brewingStand : null;
        }
    }

    public static final class Campfires {

        private Campfires() {
        }

        public static boolean isCookingDisabled(CampfireBlockEntity snapshot, int index) {
            checkIndex(index);
            return bridge(snapshot).bridge$isCookingDisabled(index);
        }

        public static boolean setCookingDisabled(CampfireBlockEntity snapshot, int index, boolean disabled) {
            checkIndex(index);
            return bridge(snapshot).bridge$setCookingDisabled(index, disabled);
        }

        public static void setAllCookingDisabled(CampfireBlockEntity snapshot, boolean disabled) {
            for (int index = 0; index < 4; index++) {
                bridge(snapshot).bridge$setCookingDisabled(index, disabled);
            }
        }

        private static CampfireBlockEntityBridge bridge(CampfireBlockEntity snapshot) {
            return (CampfireBlockEntityBridge) snapshot;
        }

        private static void checkIndex(int index) {
            Preconditions.checkArgument(index >= 0 && index < 4, "Slot index must be between 0 (incl) to 3 (incl)");
        }
    }

    public static final class LimitedRegions {

        private LimitedRegions() {
        }

        public static void setBlockState(CraftLimitedRegion region, int x, int y, int z, org.bukkit.block.BlockState state) {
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

    public static final class SculkSensors {

        private static final Map<VibrationSystem.User, SculkSensorBlockEntity> OWNERS = new WeakHashMap<>();

        private SculkSensors() {
        }

        public static synchronized void bind(SculkSensorBlockEntity sensor) {
            OWNERS.put(sensor.getVibrationUser(), sensor);
        }

        public static synchronized Integer rangeOverride(VibrationSystem.User user) {
            SculkSensorBlockEntity sensor = OWNERS.get(user);
            return sensor == null ? null : ((SculkSensorBlockEntityBridge) sensor).bridge$getRangeOverride();
        }

        public static int getListenerRange(SculkSensorBlockEntity snapshot) {
            return snapshot.getListener().getListenerRadius();
        }

        public static void setListenerRange(SculkSensorBlockEntity snapshot, int range) {
            Preconditions.checkArgument(range > 0, "Vibration listener range must be greater than 0");
            ((SculkSensorBlockEntityBridge) snapshot).bridge$setRangeOverride(range);
        }
    }
}
