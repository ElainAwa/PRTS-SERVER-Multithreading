/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.arena.ArenaLedger;
import io.izzel.arclight.common.prts.kernel.dispatch.DispatchReadings;
import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.PreparedWave;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.SuperIsland;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.WorkUnit;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

/** Checks the lifetime of the flattened graph, including updates that leave island order unchanged. */
public final class WaveGraphChecks {
    static final String WORLD = "wave-test";
    static final ModDomain.Kind ENTITY = ModDomain.Kind.ENTITY;
    private static final ModDomain.Tier REGION = ModDomain.Tier.L2_REGION;

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static SuperIsland island(int id, int width, boolean adjacent) {
        return island(id, width, adjacent, 0, (id / 2) * 32);
    }

    private static SuperIsland island(int id, int width, boolean adjacent, int offset, int z) {
        var units = new ArrayList<WorkUnit>();
        var keys = new LongOpenHashSet();
        for (int i = 0; i < 12; i++) {
            int slot = i % width;
            int x = offset + slot * ((id & 1) == 0 ? 1 : -1);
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
        int[] order = lanes.staticOrderSnapshot();
        check(wave.islandConflictGraph().hasEdge(0, 1), "initial island direction");
        wave.dispatchOrderSnapshot()[0] = -1;
        lanes.staticOrderSnapshot()[0] = -1;
        check(wave.dispatchOrderSnapshot()[0] == 0 && Arrays.equals(order, lanes.staticOrderSnapshot())
            && Arrays.equals(order, cached.laneIslandAtSlot), "mutable snapshot corrupted a wave");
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
        check(reversed != cached && reversed.nodeIsland[0] == 1, "stale bounded slots");
        check(wave.islandConflictGraph().hasEdge(0, 1) && !wave.islandConflictGraph().hasEdge(1, 0),
            "cost reversed an island dependency");
        // Slot order changed. The 12 nodes in the second slot still feed the first through the join.
        int join = reversed.totalNodes;
        check(reversed.unifiedGraph.hasEdge(12, join) && reversed.unifiedGraph.hasEdge(join, 0),
            "reordered slots changed the dependency");
        int epoch = lanes.orderEpoch();
        lanes.recordIslandCostExternal(1, 100000);
        for (int run = 0; run < 16; run++) lanes.refreshOrderExternal(WORLD, ENTITY);
        var reordered = wave.getOrBuildUnifiedGraph(lanes);
        check(lanes.orderEpoch() != epoch && lanes.dispatchOrderSnapshot()[0] == 1, "lane cost did not change");
        int base = reordered.flatBoundedCount;
        check(reordered == reversed && Arrays.equals(order, reordered.laneIslandAtSlot)
            && reordered.unifiedGraph.hasEdge(base, base + 1), "cost changed the static lane graph");
        var replacement = lanes();
        var rebuilt = wave.getOrBuildUnifiedGraph(replacement);
        check(rebuilt != reordered && rebuilt.laneWave == replacement, "reused another lane wave");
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
        check(changed == cached && wave.chunkDagGraph(0) == before
            && changed.unifiedGraph.hasEdge(source, target) && !changed.unifiedGraph.hasEdge(target, source),
            "cost reversed a shard dependency");
        if (recompose) {
            check(parent.chunkDagGraph(0) == before && old == parent.getOrBuildUnifiedGraph(lanes),
                "recomposed wave mutated parent's graph");
        }
    }

    private static void roots() {
        var wave = bounded(1, 12);
        var lanes = lanes();
        int[] order = wave.chunkDagGraph(1).initialReadyNodes();
        var old = wave.getOrBuildUnifiedGraph(lanes);
        wave.recordShardCostExternal(1, order[order.length - 1], 10_000_000);
        wave.refreshOrderExternal(WORLD, ENTITY);
        check(Arrays.equals(order, wave.chunkDagGraph(1).initialReadyNodes())
            && old == wave.getOrBuildUnifiedGraph(lanes), "shard timing reordered roots");
    }

    private static void joins() throws Exception {
        var wave = bounded(1, 12);
        int[] bases = {0, 12}, tails = {-1, -1};
        var from = new IntArrayList();
        var to = new IntArrayList();
        ModTopologyWaveRuntime.appendIslandConflictEdges(wave, bases, tails, from, to);
        check(from.size() == 144, "direct representation changed");
        from.clear();
        to.clear();
        int joins = ModTopologyWaveRuntime.appendIslandConflictEdges(wave, bases, tails, from, to, 24);
        check(joins == 1 && from.size() == 24, "join size");
        var graph = FlatDagScheduler.Graph.buildWithBarriers(25, from.elements(), to.elements(),
            from.size(), null, 24, 1);
        check(graph.longestPathDepth() == 3, "join consumed an external permit");
        var seen = new AtomicInteger();
        FlatDagScheduler.execute(null, graph, id -> {
            check(id < 24 && (id < 12 || seen.get() >= 12), "sequential join");
            seen.incrementAndGet();
        }, false, false);
        check(seen.get() == 24, "sequential payload count");

        // Hold one predecessor. Releasing the synthetic join must never bypass it.
        from.add(25);
        to.add(0);
        var gated = FlatDagScheduler.Graph.buildWithBarriers(26, from.elements(), to.elements(),
            from.size(), new int[]{25}, 24, 1);
        check(gated.longestPathDepth() == 4, "external gate depth");
        var cancelled = FlatDagScheduler.launchAsync(null, gated,
            id -> { throw new AssertionError("ran cancelled task"); });
        cancelled.cancelUnstartedAndReleaseGates();
        cancelled.await(false, true);
        var pool = WorkerPool.open(new WorkerPool.Spec(4, "join-check-", 5, 16, 1),
            0, new DispatchReadings(), new ArenaLedger());
        try {
            for (int round = 0; round < 100; round++) {
                var runs = new AtomicIntegerArray(24);
                var count = new AtomicInteger();
                var exec = FlatDagScheduler.launchAsync(pool, gated, id -> {
                    check(runs.incrementAndGet(id) == 1, "duplicate payload");
                    if (id < 12) count.incrementAndGet();
                    else check(count.get() == 12, "entry preceded an exit");
                }, (target, id, body) -> {
                    check(id < 24, "internal node acquired a lane");
                    return false;
                }, 4);
                exec.releaseGate(24);
                exec.releaseGate(25);
                exec.releaseGate(25);
                exec.future().get(10, TimeUnit.SECONDS);
                for (int i = 0; i < 24; i++) check(runs.get(i) == 1, "lost payload");
            }
        } finally {
            check(pool.shutdown(true, true, 5000).terminated(), "join worker leak");
        }

        from.clear();
        to.clear();
        check(ModTopologyWaveRuntime.appendIslandConflictEdges(wave, bases, new int[]{24, -1},
            from, to, 25) == 0 && from.size() == 12 && from.getInt(0) == 24, "tail bypass");
        var star = new PreparedWave(WORLD, new SuperIsland[]{island(0, 12, false),
            island(1, 12, false), island(2, 12, false, 11, 0)}, null, true, 36);
        from.clear();
        to.clear();
        check(ModTopologyWaveRuntime.appendIslandConflictEdges(star, new int[]{0, 12, 24},
            new int[]{-1, -1, -1}, from, to, 36) == 1 && from.size() == 36, "shared join");
        var fan = FlatDagScheduler.Graph.buildWithBarriers(37, from.elements(), to.elements(),
            from.size(), null, 36, 1);
        for (int i = 0; i < 36; i++)
            check(i < 12 ? fan.hasEdge(i, 36) : fan.hasEdge(36, i), "missing dependency");
        var small = bounded(1, 6);
        from.clear();
        to.clear();
        check(ModTopologyWaveRuntime.appendIslandConflictEdges(small, new int[]{0, 6}, tails,
            from, to, 12) == 0 && from.size() == 36, "small graph expanded");
    }

    public static void main(String[] args) throws Exception {
        joins();
        shard(false);
        shard(true);
        roots();
        stable();
        System.out.println("Wave graph checks passed");
    }
}
