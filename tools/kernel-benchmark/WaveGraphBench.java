/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler;
import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler.Graph;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.PreparedWave;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntConsumer;

import static io.izzel.arclight.common.prts.kernel.domain.modcompat.WaveGraphChecks.*;

/** Measures the real unified graph cache and isolates the cost of a complete bipartite dependency. */
public final class WaveGraphBench {
    private static final int PAIRS = 16;
    private static final int WARMUP = 512;
    private static final int SAMPLES = 121;
    private static volatile Object sink;

    private static void cache(boolean reverse) {
        PreparedWave wave = bounded(PAIRS, 12);
        PreparedWave lanes = lanes();
        var prev = wave.getOrBuildUnifiedGraph(lanes);
        int misses = 0;
        long[] times = new long[SAMPLES];
        for (int sample = -WARMUP; sample < SAMPLES; sample++) {
            long start = System.nanoTime();
            for (int run = 0; run < 64; run++) {
                int hot = reverse ? run / 16 % 2 : 0;
                for (int i = 0; i < PAIRS * 2; i++) {
                    wave.recordIslandCostExternal(i, i % 2 == hot ? 10000 : 1000);
                }
                wave.refreshOrderExternal(WORLD, ENTITY);
                lanes.refreshOrderExternal(WORLD, ENTITY);
                var next = wave.getOrBuildUnifiedGraph(lanes);
                if (sample >= 0 && next != prev) misses++;
                prev = next;
            }
            sink = prev;
            if (sample >= 0) times[sample] = System.nanoTime() - start;
        }
        Arrays.sort(times);
        System.out.printf(Locale.ROOT, "cache reverse=%b misses=%d/%d median64ns=%d p95ns=%d%n",
            reverse, misses, SAMPLES * 64, times[SAMPLES / 2], times[114]);
    }

    private static Graph shape(int width, boolean join) {
        int n = 2 * PAIRS * width;
        var from = new IntArrayList();
        var to = new IntArrayList();
        for (int pair = 0; pair < PAIRS; pair++) {
            int offset = pair * width * 2;
            for (int i = 0; i < width; i++) {
                if (join) {
                    from.add(offset + i);
                    to.add(n + pair);
                    from.add(n + pair);
                    to.add(offset + width + i);
                } else {
                    for (int j = 0; j < width; j++) {
                        from.add(offset + i);
                        to.add(offset + width + j);
                    }
                }
            }
        }
        return Graph.build(n + (join ? PAIRS : 0), from.elements(), to.elements(), from.size());
    }

    private static void compare(int width) {
        int n = PAIRS * 2 * width;
        int[] barriers = new int[PAIRS];
        for (int i = 0; i < PAIRS; i++) barriers[i] = n + i;
        Graph[] graphs = {shape(width, false), shape(width, true)};
        long[][] times = new long[2][SAMPLES];
        int[] count = new int[PAIRS];
        IntConsumer body = id -> {
            int pair = id / (width * 2);
            if (id / width % 2 == 0) count[pair]++;
            else check(count[pair] == width, "early entry");
        };
        for (int sample = -WARMUP; sample < SAMPLES; sample++) {
            for (int step = 0; step < 2; step++) {
                int mode = (sample + step) & 1;
                long start = System.nanoTime();
                for (int r = 0; r < 8; r++) {
                    Arrays.fill(count, 0);
                    var exec = FlatDagScheduler.launchAsync(null, graphs[mode], body, null, 1,
                        mode == 0 ? null : barriers);
                    while (exec.tryStealOne()) { /* isolate scheduling without parking or pool jitter */ }
                    check(exec.isDone(), "stalled join");
                    exec.await(false, false);
                }
                if (sample >= 0) times[mode][sample] = (System.nanoTime() - start) / 8;
            }
        }
        for (long[] t : times) Arrays.sort(t);
        System.out.printf(Locale.ROOT, "width=%d directEdges=%d joinEdges=%d directNs=%d joinNs=%d%n",
            width, graphs[0].edgeCount(), graphs[1].edgeCount(), times[0][SAMPLES / 2], times[1][SAMPLES / 2]);
    }

    public static void main(String[] args) {
        cache(false);
        cache(true);
        for (int width : new int[]{2, 4, 6, 8, 12}) compare(width);
    }
}
