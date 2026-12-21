/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.level.block.entity;

public interface CampfireBlockEntityBridge {

    default boolean bridge$isCookingDisabled(int index) {
        return false;
    }

    default boolean bridge$setCookingDisabled(int index, boolean disabled) {
        return false;
    }
}
