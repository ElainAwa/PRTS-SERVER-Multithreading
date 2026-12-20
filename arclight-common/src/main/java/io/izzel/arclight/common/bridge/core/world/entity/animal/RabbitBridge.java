/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.animal;

public interface RabbitBridge {

    default int bridge$getMoreCarrotTicks() {
        throw new AssertionError();
    }

    default void bridge$setMoreCarrotTicks(int ticks) {
        throw new AssertionError();
    }
}
