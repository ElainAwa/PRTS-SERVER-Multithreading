/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.monster;

import java.util.UUID;

public interface ZombieVillagerBridge {

    default void bridge$startConverting(UUID starter, int time, boolean broadcastEntityEvent) {
        throw new AssertionError();
    }
}
