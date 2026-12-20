/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

public interface EndermiteBridge {

    default int bridge$getLife() {
        throw new AssertionError();
    }

    default void bridge$setLife(int life) {
        throw new AssertionError();
    }
}
