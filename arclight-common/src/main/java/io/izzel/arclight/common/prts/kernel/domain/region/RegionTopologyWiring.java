/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.region;


import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.ChunkPos;

import java.util.concurrent.ConcurrentHashMap;

/** Per-world 8-connected macro-region topology registry shared by readouts and schedulers. */
public final class RegionTopologyWiring {

    private static final ConcurrentHashMap<String, RegionTopology> TOPOLOGIES =
        new ConcurrentHashMap<>();

    private RegionTopologyWiring() {
    }

    /** Updates the world's topology and lock-free macro-region snapshot from loaded chunks. */
    public static void observe(String worldId, long[] chunks) {
        if (worldId == null || chunks == null) {
            return;
        }
        RegionTopology topology = TOPOLOGIES.computeIfAbsent(worldId, RegionTopology::new);
        topology.syncObserved(chunks);
    }

    /** Updates the world's macro-region snapshot from an array of ticking {@link ChunkHolder}s. */
    public static void observeChunkHolders(String worldId, ChunkHolder[] holders) {
        if (worldId == null || holders == null) {
            return;
        }
        int n = holders.length;
        long[] packed = new long[n];
        int size = 0;
        for (int i = 0; i < n; i++) {
            ChunkHolder h = holders[i];
            if (h != null) {
                ChunkPos cp = h.getPos();
                packed[size++] = RegionTopology.pack(cp.x, cp.z);
            }
        }
        if (size != n) {
            packed = java.util.Arrays.copyOf(packed, size);
        }
        observe(worldId, packed);
    }

    /** Evicts cached topology state for an unloaded world. */
    public static void evictWorld(String worldId) {
        if (worldId != null) {
            TOPOLOGIES.remove(worldId);
        }
    }

    public static RegionTopology topology(String worldId) {
        return worldId == null ? null : TOPOLOGIES.get(worldId);
    }

    /** Returns the latest lock-free macro-region snapshot for {@code worldId}, or null. */
    public static RegionTopology.MacroRegionSnapshot snapshot(String worldId) {
        RegionTopology topology = worldId == null ? null : TOPOLOGIES.get(worldId);
        return topology == null ? null : topology.snapshot();
    }

    public static void resetReadout(String worldId) {
        RegionTopology topology = worldId == null ? null : TOPOLOGIES.get(worldId);
        if (topology != null) {
            topology.resetReadout();
        }
    }

    public static void clear() {
        TOPOLOGIES.clear();
    }
}
