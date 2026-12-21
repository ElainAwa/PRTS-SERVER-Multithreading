/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.item;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

public interface FallingBlockEntityBridge {

    default BlockState bridge$getBlockState() {
        return null;
    }

    default void bridge$setBlockState(BlockState state) {
    }

    default CompoundTag bridge$getBlockData() {
        return null;
    }

    default void bridge$setBlockData(CompoundTag data) {
    }

    default boolean bridge$doesAutoExpire() {
        return true;
    }

    default void bridge$setAutoExpire(boolean autoExpire) {
    }
}
