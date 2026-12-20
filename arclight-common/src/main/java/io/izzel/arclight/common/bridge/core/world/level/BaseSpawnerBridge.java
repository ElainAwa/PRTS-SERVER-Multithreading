package io.izzel.arclight.common.bridge.core.world.level;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.SpawnData;

public interface BaseSpawnerBridge {

    int bridge$requiredPlayerRange();

    default boolean bridge$isNearPlayer(Level level, BlockPos pos) {
        throw new AssertionError();
    }

    default void bridge$delay(Level level, BlockPos pos) {
        throw new AssertionError();
    }

    default void bridge$setNextSpawnData(Level level, BlockPos pos, SpawnData spawnData) {
        throw new AssertionError();
    }

    default SpawnData bridge$getNextSpawnData() {
        throw new AssertionError();
    }
}
