/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.animal;

public interface CatBridge {

    default boolean bridge$isRelaxStateOne() {
        return false;
    }

    default void bridge$setRelaxStateOne(boolean relaxStateOne) {
    }
}
