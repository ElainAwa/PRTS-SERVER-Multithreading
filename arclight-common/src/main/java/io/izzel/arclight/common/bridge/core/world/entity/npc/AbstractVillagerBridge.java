/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.npc;

public interface AbstractVillagerBridge {

    default void bridge$resetOffers() {
        throw new AssertionError();
    }
}
