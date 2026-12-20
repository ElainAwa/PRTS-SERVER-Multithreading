/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

import net.minecraft.core.BlockPos;

public interface PhantomBridge {

    default boolean bridge$shouldBurnInDay() {
        return true;
    }

    default void bridge$setShouldBurnInDay(boolean shouldBurnInDay) {
    }

    default BlockPos bridge$getAnchorPoint() {
        return BlockPos.ZERO;
    }

    default void bridge$setAnchorPoint(BlockPos anchorPoint) {
    }

    default java.util.UUID bridge$getSpawningEntity() {
        return null;
    }

    default void bridge$setSpawningEntity(java.util.UUID spawningEntity) {
    }
}
