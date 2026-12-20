package io.izzel.arclight.common.bridge.core.tileentity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public interface SculkCatalystListenerBridge {

    void bridge$setLevel(Level level);

    default void bridge$bloom(ServerLevel level, BlockPos pos, BlockState state, RandomSource random) {
        throw new AssertionError();
    }
}
