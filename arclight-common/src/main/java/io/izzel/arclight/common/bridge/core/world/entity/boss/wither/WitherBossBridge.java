/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.boss.wither;

public interface WitherBossBridge {

    default boolean bridge$canTravelThroughPortals() {
        return false;
    }

    default void bridge$setCanTravelThroughPortals(boolean canPortal) {
    }
}
