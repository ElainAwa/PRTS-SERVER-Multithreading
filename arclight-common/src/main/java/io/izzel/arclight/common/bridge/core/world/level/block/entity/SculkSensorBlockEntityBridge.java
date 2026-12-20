/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.level.block.entity;

public interface SculkSensorBlockEntityBridge {

    default Integer bridge$getRangeOverride() {
        return null;
    }

    default void bridge$setRangeOverride(int range) {
    }
}
