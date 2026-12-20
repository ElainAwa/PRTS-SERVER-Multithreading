/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.npc;

public interface VillagerBridge {

    default void bridge$increaseMerchantCareer() {
        throw new AssertionError();
    }

    default boolean bridge$updateTrades(int amount) {
        throw new AssertionError();
    }

    default int bridge$getRestocksToday() {
        return 0;
    }

    default void bridge$setRestocksToday(int restocksToday) {
    }
}
