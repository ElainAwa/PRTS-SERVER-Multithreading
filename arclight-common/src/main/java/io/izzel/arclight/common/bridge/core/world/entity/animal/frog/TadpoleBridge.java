/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.animal.frog;

public interface TadpoleBridge {

    default boolean bridge$getAgeLock() {
        return false;
    }

    default void bridge$setAgeLock(boolean ageLocked) {
    }
}
