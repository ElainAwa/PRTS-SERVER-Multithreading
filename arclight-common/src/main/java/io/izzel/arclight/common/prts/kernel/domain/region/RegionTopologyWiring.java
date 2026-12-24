/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.region;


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
