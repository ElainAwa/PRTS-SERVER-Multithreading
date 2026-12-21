/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.animal.horse;

public interface AbstractHorseBridge {

    default boolean bridge$isMouthOpen() {
        return false;
    }

    default void bridge$setMouthOpen(boolean open) {
    }
}
