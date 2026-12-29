/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.PreparedWave;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.SuperIsland;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.WorkUnit;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Checks the lifetime of the flattened graph, including updates that leave island order unchanged. */
public final class WaveGraphChecks {
    static final String WORLD = "wave-test";
    static final ModDomain.Kind ENTITY = ModDomain.Kind.ENTITY;
    private static final ModDomain.Tier REGION = ModDomain.Tier.L2_REGION;

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static SuperIsland island(int id, int width, boolean adjacent) {
        var units = new ArrayList<WorkUnit>();
        var keys = new LongOpenHashSet();
        for (int i = 0; i < 12; i++) {
            int slot = i % width;
            int x = slot * ((id & 1) == 0 ? 1 : -1);
            int z = (id / 2) * 32;
            int halo = adjacent && slot == 0 ? 1 : 0;
            units.add(new WorkUnit(WORLD, "spatial", ENTITY, REGION, "", "",
                new long[]{ChunkPos.asLong(x, z)}, halo, () -> {}));
            for (int dx = -halo; dx <= halo; dx++)
                for (int dz = -halo; dz <= halo; dz++)
                    keys.add(ChunkPos.asLong(x + dx, z + dz));
        }
        return new SuperIsland(id, units, new String[0], keys, "test", "test", REGION);
    }

    static PreparedWave bounded(int pairs, int width) {
        var islands = new SuperIsland[pairs * 2];
        for (int i = 0; i < islands.length; i++) islands[i] = island(i, width, false);
        return new PreparedWave(WORLD, islands, null, true, 12 * islands.length);
    }

    static PreparedWave lanes() {
        var islands = new SuperIsland[2];
        for (int i = 0; i < islands.length; i++)
            islands[i] = new SuperIsland(i, List.of(), new String[]{"lane" + i},
                LongOpenHashSet.of(ChunkPos.asLong(400 + i, 0)), "test", "test", ModDomain.Tier.L1_LANE);
        return new PreparedWave(WORLD, islands, null, false, 0);
    }

    private static void stable() {
        var wave = bounded(1, 12);
        var lanes = lanes();
        var cached = wave.getOrBuildUnifiedGraph(lanes);
        for (int run = 1; run <= 64; run++) {
            wave.recordIslandCostExternal(0, 5000);
            wave.recordIslandCostExternal(1, 1000);
            wave.refreshOrderExternal(WORLD, ENTITY);
            lanes.refreshOrderExternal(WORLD, ENTITY);
            check(cached == wave.getOrBuildUnifiedGraph(lanes), "stable cache miss at run " + run);
        }
        for (int run = 0; run < 16; run++) {
            wave.recordIslandCostExternal(1, 100000);
            wave.refreshOrderExternal(WORLD, ENTITY);
        }
        var reversed = wave.getOrBuildUnifiedGraph(lanes);
        check(reversed != cached && reversed.nodeIsland[0] == 1 && wave.islandConflictGraph().hasEdge(1, 0),
            "stale island order");
        lanes.recordIslandCostExternal(1, 100000);
        for (int run = 0; run < 16; run++) lanes.refreshOrderExternal(WORLD, ENTITY);
        var reordered = wave.getOrBuildUnifiedGraph(lanes);
        check(reordered != reversed && reordered.laneIslandAtSlot[0] == 1, "stale lane slots");
    }

    private static void shard(boolean recompose) {
        var parent = new PreparedWave(WORLD, new SuperIsland[]{island(0, 12, true)}, null, true, 12);
        var lanes = lanes();
        var before = parent.chunkDagGraph(0);
        var old = parent.getOrBuildUnifiedGraph(lanes);
        var wave = recompose ? parent.filterByMask(new boolean[]{true}) : parent;
        var cached = wave.getOrBuildUnifiedGraph(lanes);
        int source = -1, target = -1;
        for (int i = 0; i < before.nodeCount(); i++) {
            if (!before.isLeaf(i)) {
                source = i;
                target = before.edgeTarget(before.edgeStart(i));
                break;
            }
        }
        check(source >= 0, "missing shard pair");
        wave.recordShardCostExternal(0, target, 10_000_000);
        wave.refreshOrderExternal(WORLD, ENTITY);
        var changed = wave.getOrBuildUnifiedGraph(lanes);
        check(changed != cached && changed.unifiedGraph.hasEdge(target, source), "stale shard direction");
        if (recompose) {
            check(parent.chunkDagGraph(0) == before && old == parent.getOrBuildUnifiedGraph(lanes),
                "recomposed wave mutated parent's graph");
        }
    }

    private static void roots() {
        var wave = bounded(1, 12);
        var lanes = lanes();
        int[] order = wave.chunkDagGraph(1).initialReadyNodes().clone();
        var old = wave.getOrBuildUnifiedGraph(lanes);
        wave.recordShardCostExternal(1, order[order.length - 1], 10_000_000);
        wave.refreshOrderExternal(WORLD, ENTITY);
        check(!Arrays.equals(order, wave.chunkDagGraph(1).initialReadyNodes())
            && old != wave.getOrBuildUnifiedGraph(lanes), "root order not invalidated");
    }

    public static void main(String[] args) {
        shard(false);
        shard(true);
        roots();
        stable();
        System.out.println("Wave graph checks passed");
    }
}
