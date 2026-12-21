/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

public interface VexBridge {

    default boolean bridge$hasLimitedLife() {
        return false;
    }

    default void bridge$setHasLimitedLife(boolean hasLimitedLife) {
    }

    default int bridge$getLimitedLifeTicks() {
        return 0;
    }

    default void bridge$setLimitedLifeTicks(int ticks) {
    }
}
