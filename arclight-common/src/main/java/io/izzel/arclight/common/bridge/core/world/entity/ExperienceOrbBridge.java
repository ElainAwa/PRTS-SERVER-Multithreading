/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity;

public interface ExperienceOrbBridge {

    default int bridge$getCount() {
        return 1;
    }

    default void bridge$setCount(int count) {
    }
}
