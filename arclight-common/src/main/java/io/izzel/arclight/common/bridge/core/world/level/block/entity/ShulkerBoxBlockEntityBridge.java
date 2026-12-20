/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.level.block.entity;

public interface ShulkerBoxBlockEntityBridge {

    default boolean bridge$isOpened() {
        return false;
    }
}
