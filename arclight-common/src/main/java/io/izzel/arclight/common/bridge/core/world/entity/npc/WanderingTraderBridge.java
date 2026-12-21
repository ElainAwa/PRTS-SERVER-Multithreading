/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.npc;

import net.minecraft.core.BlockPos;

public interface WanderingTraderBridge {

    default boolean bridge$canDrinkPotion() {
        return true;
    }

    default void bridge$setCanDrinkPotion(boolean canDrinkPotion) {
    }

    default boolean bridge$canDrinkMilk() {
        return true;
    }

    default void bridge$setCanDrinkMilk(boolean canDrinkMilk) {
    }

    default BlockPos bridge$getWanderTarget() {
        return null;
    }
}
