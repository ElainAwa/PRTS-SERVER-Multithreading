/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.animal;

import net.kyori.adventure.util.TriState;

public interface BeeBridge {

    default int bridge$getCropsGrownSincePollination() {
        return 0;
    }

    default void bridge$setCropsGrownSincePollination(int crops) {
    }

    default int bridge$getTicksSincePollination() {
        return 0;
    }

    default void bridge$setTicksSincePollination(int ticks) {
    }

    default boolean bridge$isRolling() {
        return false;
    }

    default void bridge$setRolling(boolean rolling) {
    }

    default TriState bridge$getRollingOverride() {
        return TriState.NOT_SET;
    }

    default void bridge$setRollingOverride(TriState override) {
    }
}
