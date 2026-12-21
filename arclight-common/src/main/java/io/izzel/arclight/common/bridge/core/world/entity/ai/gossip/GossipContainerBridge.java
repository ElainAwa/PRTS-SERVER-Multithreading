/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.ai.gossip;

import net.minecraft.world.entity.ai.gossip.GossipType;

import java.util.Map;
import java.util.UUID;

public interface GossipContainerBridge {

    default Map<UUID, Map<GossipType, Integer>> bridge$getGossipEntries() {
        throw new AssertionError();
    }

    default void bridge$ensureGossip(UUID uuid) {
        throw new AssertionError();
    }

    default void bridge$setGossip(UUID uuid, GossipType type, int value) {
        throw new AssertionError();
    }

    default void bridge$clearGossips() {
        throw new AssertionError();
    }
}
