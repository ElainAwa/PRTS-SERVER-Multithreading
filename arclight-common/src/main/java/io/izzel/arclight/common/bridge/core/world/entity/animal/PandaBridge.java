/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.animal;

public interface PandaBridge {

    default int bridge$getEatCounter() {
        return 0;
    }

    default void bridge$setEatCounter(int ticks) {
    }
}
