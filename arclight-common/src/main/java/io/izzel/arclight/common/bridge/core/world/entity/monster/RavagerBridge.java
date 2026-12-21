/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

public interface RavagerBridge {

    default void bridge$setAttackTick(int ticks) {
    }

    default void bridge$setStunnedTick(int ticks) {
    }

    default void bridge$setRoarTick(int ticks) {
    }
}
