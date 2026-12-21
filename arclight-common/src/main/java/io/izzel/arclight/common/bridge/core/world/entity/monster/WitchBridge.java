/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

public interface WitchBridge {

    default int bridge$getUsingTime() {
        return 0;
    }

    default void bridge$setUsingTime(int usingTime) {
    }

    default void bridge$applyDrinkModifiers() {
    }
}
