/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.projectile;

import net.minecraft.core.Direction;

public interface ShulkerBulletBridge {

    default Direction bridge$getCurrentMoveDirection() {
        return null;
    }

    default void bridge$setCurrentMoveDirection(Direction direction) {
    }

    default int bridge$getFlightSteps() {
        return 0;
    }

    default void bridge$setFlightSteps(int steps) {
    }

    default double bridge$getTargetDeltaX() {
        return 0.0D;
    }

    default double bridge$getTargetDeltaY() {
        return 0.0D;
    }

    default double bridge$getTargetDeltaZ() {
        return 0.0D;
    }

    default void bridge$setTargetDelta(double x, double y, double z) {
    }
}
