/* SPDX-License-Identifier: GPL-3.0-or-later */
import com.sun.management.ThreadMXBean;
import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler.Graph;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

/**
 * Standalone construction microbenchmark. Run with a JDK 21 HotSpot VM and the compiled common
 * classes plus fastutil on the classpath. Compare checksums before comparing medians across forks.
 * Only graph construction is timed. No workers, tick bodies or world data are involved.
 */
public final class GraphBench {
    private static final int SIDE = 64;
    private static final int WARMUP = 40;
    private static final int SAMPLES = 61;
    private static volatile long result;

    private enum Shape {
        DENSE_FIXED, DENSE_MIXED, SPARSE_MIXED, ZERO_RADIUS
    }

    private static long checksum(Graph graph) {
        long h = Arrays.hashCode(graph.initialReadyNodes());
        for (int u = 0; u < graph.nodeCount(); u++) {
            h = h * 31 + graph.edgeStart(u);
            for (int j = graph.edgeStart(u); j < graph.edgeEnd(u); j++) {
                h = h * 31 + graph.edgeTarget(j);
            }
        }
        return h;
    }

    public static void main(String[] args) {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        if (bean == null || !bean.isThreadAllocatedMemorySupported()) {
            throw new IllegalStateException("Use a JVM with per-thread allocation counters");
        }
        if (!bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        Random random = new Random(836);
        for (Shape shape : Shape.values()) {
            int n = SIDE * SIDE;
            long[] keys = new long[n];
            int[] weights = new int[n];
            int[] radii = new int[n];
            for (int i = 0; i < n; i++) {
                long x = i % SIDE * (shape == Shape.SPARSE_MIXED ? 5L : 1L);
                keys[i] = x | ((long) (i / SIDE) << 32);
                weights[i] = random.nextInt(100);
                radii[i] = shape == Shape.ZERO_RADIUS ? 0 : random.nextInt(3);
            }
            long[] times = new long[SAMPLES];
            long bytes = 0;
            for (int i = -WARMUP; i < SAMPLES; i++) {
                long allocated = bean.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                Graph graph = shape == Shape.DENSE_FIXED
                        ? Graph.buildChunkNeighborhood(keys, weights, 2)
                        : Graph.buildHeterogeneousChunkNeighborhood(keys, weights, radii);
                long elapsed = System.nanoTime() - start;
                if (i >= 0) {
                    times[i] = elapsed;
                    bytes += bean.getCurrentThreadAllocatedBytes() - allocated;
                }
                long hash = checksum(graph);
                if (i > -WARMUP && hash != result) {
                    throw new AssertionError("Unstable graph for " + shape);
                }
                result = hash;
            }
            Arrays.sort(times);
            System.out.printf(Locale.ROOT,
                    "shape %s checksum %x median %.3f ms p95 %.3f ms allocated %d B%n",
                    shape, result, times[SAMPLES / 2] / 1e6, times[(int) Math.ceil(SAMPLES * 0.95) - 1] / 1e6,
                    bytes / SAMPLES);
        }
    }
}
