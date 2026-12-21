/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity;

public interface LightningBoltBridge {

    default int bridge$getFlashes() {
        throw new AssertionError();
    }

    default void bridge$setFlashes(int flashes) {
        throw new AssertionError();
    }
}
