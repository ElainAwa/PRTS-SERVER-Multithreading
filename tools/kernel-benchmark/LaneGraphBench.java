/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler.Graph;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.PreparedWave;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.SuperIsland;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Compares ordered lane graphs with the original pairwise loop on identical prepared waves. */
public final class LaneGraphBench {
    private static volatile Graph sink;

    public static void main(String[] args) {
        run("small", 4);
        run("dense", 64);
        run("sparse", 128);
        run("skew", 128);
        run("line", 512);
    }

    private static void run(String shape, int n) {
        var islands = new SuperIsland[n];
        int[][] orders = new int[2][n];
        for (int i = 0; i < n; i++) {
            orders[0][i] = i;
            orders[1][i] = n - i - 1;
            var chunks = new LongOpenHashSet();
            int size = shape.equals("dense") ? 9 : shape.equals("skew") && i == 0 ? 1024 : 1;
            int x = shape.equals("dense") ? 0 : shape.equals("line") ? i : i * 8;
            for (int j = 0; j < size; j++) {
                chunks.add(ChunkPos.asLong(x, j));
            }
            islands[i] = new SuperIsland(i, List.of(), new String[]{"lane" + i}, chunks,
                "bench", "bench", ModDomain.Tier.L1_LANE);
        }
        var wave = new PreparedWave("bench", islands, null, false, n);
        for (int[] order : orders) {
            Graph reference = pairwise(islands, order);
            Graph candidate = wave.laneGraph(order);
            check(reference, candidate);
            if (candidate != wave.laneGraph(order)) {
                throw new AssertionError("Stable order did not reuse its graph");
            }
        }
        long[][] times = new long[3][61];
        for (int i = 0; i < 101; i++) {
            // Changing order on every iteration forces one miss before the stable-order lookup.
            int[] order = orders[i & 1];
            for (int step = 0; step < 3; step++) {
                int mode = i % 2 == 0 ? step : (step + 1) % 3;
                long start = System.nanoTime();
                sink = mode == 0 ? pairwise(islands, order) : wave.laneGraph(order);
                long elapsed = System.nanoTime() - start;
                if (i >= 40) {
                    times[mode][i - 40] = elapsed;
                }
            }
        }
        for (long[] samples : times) {
            Arrays.sort(samples);
        }
        System.out.printf(Locale.ROOT, "shape %s nodes %d edges %d pairwise %d rebuilt %d cached %d ns%n",
            shape, n, sink.edgeCount(), times[0][30], times[1][30], times[2][30]);
    }

    private static Graph pairwise(SuperIsland[] islands, int[] order) {
        var from = new IntArrayList(islands.length * 2);
        var to = new IntArrayList(islands.length * 2);
        for (int a = 0; a < order.length; a++) {
            var chunks = islands[order[a]].footprintChunks();
            for (int b = a + 1; b < order.length; b++) {
                if (ModTopologyWaveRuntime.footprintsOverlapWithinOne(chunks, islands[order[b]].footprintChunks())) {
                    from.add(a);
                    to.add(b);
                }
            }
        }
        return Graph.build(islands.length, from.elements(), to.elements(), from.size());
    }

    private static void check(Graph a, Graph b) {
        if (a.edgeCount() != b.edgeCount() || !Arrays.equals(a.initialReadyNodes(), b.initialReadyNodes())) {
            throw new AssertionError("Root or edge count mismatch");
        }
        for (int i = 0; i < a.nodeCount(); i++) {
            if (a.edgeStart(i) != b.edgeStart(i) || a.edgeEnd(i) != b.edgeEnd(i)) {
                throw new AssertionError("Edge index mismatch");
            }
            for (int edge = a.edgeStart(i); edge < a.edgeEnd(i); edge++) {
                if (a.edgeTarget(edge) != b.edgeTarget(edge)) {
                    throw new AssertionError("Edge order mismatch");
                }
            }
        }
    }
}
