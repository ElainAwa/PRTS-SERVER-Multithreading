/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.level.block.entity;

public interface ContainerOpenersCounterBridge {

    default boolean bridge$isOpened() {
        return false;
    }
}
