/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

public interface AbstractSkeletonBridge {

    default boolean bridge$shouldBurnInDay() {
        return true;
    }

    default void bridge$setShouldBurnInDay(boolean shouldBurnInDay) {
    }
}
