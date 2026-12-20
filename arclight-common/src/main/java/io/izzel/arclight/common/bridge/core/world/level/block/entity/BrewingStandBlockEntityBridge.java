/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.level.block.entity;

public interface BrewingStandBlockEntityBridge {

    default int bridge$getRecipeBrewTime() {
        return 400;
    }

    default void bridge$setRecipeBrewTime(int recipeBrewTime) {
    }
}
