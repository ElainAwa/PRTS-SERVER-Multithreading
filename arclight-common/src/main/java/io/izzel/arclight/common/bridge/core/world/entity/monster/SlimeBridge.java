/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

public interface SlimeBridge {

    default boolean bridge$canWander() {
        return true;
    }

    default void bridge$setWander(boolean canWander) {
    }
}
