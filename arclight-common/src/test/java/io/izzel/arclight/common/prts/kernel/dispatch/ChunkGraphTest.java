/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ChunkGraphTest {
    @Test
    void everyOverlappingPairHasExactlyOneEdge() {
        Random random = new Random(836);
        for (int sample = 0; sample < 160; sample++) {
            int n = 1 + random.nextInt(64);
            long[] keys = new long[n];
            int[] weights = new int[n];
            int[] radii = new int[n];
            for (int i = 0; i < n; i++) {
                int x = sample % 2 == 0 ? i % 8 - 4 : random.nextInt(9) - 4;
                int z = sample % 2 == 0 ? i / 8 - 4 : random.nextInt(9) - 4;
                keys[i] = (long) z << 32 | Integer.toUnsignedLong(x);
                weights[i] = random.nextInt(4);
                radii[i] = sample % 5 == 0 ? 0 : random.nextInt(3);
            }
            verify(FlatDagScheduler.Graph.buildHeterogeneousChunkNeighborhood(keys, weights, radii),
                keys, radii, 0);
            verify(FlatDagScheduler.Graph.buildChunkNeighborhood(keys, weights, 2), keys, null, 2);
        }
    }

    private static void verify(FlatDagScheduler.Graph graph, long[] keys, int[] radii, int radius) {
        int edges = 0;
        for (int u = 0; u < keys.length; u++) {
            for (int v = 0; v < u; v++) {
                int dx = Math.abs((int) keys[u] - (int) keys[v]);
                int dz = Math.abs((int) (keys[u] >> 32) - (int) (keys[v] >> 32));
                int reach = radii == null ? radius : radii[u] + radii[v];
                boolean conflict = Math.max(dx, dz) <= reach;
                assertEquals(conflict, graph.hasEdge(u, v) || graph.hasEdge(v, u));
                if (conflict) {
                    edges++;
                }
            }
        }
        assertEquals(edges, graph.edgeCount());
        boolean[] seen = new boolean[keys.length];
        FlatDagScheduler.execute(null, graph, u -> {
            assertFalse(seen[u]);
            seen[u] = true;
            for (int e = graph.edgeStart(u); e < graph.edgeEnd(u); e++) {
                assertFalse(seen[graph.edgeTarget(e)]);
            }
        }, false, false);
        for (boolean visited : seen) {
            assertTrue(visited);
        }
    }

    @Test
    void isolatedRootsKeepWeightThenSignedKeyOrder() {
        long[] keys = {8, -8, 4, 0};
        int[] weights = {2, 2, 1, 3};
        var graph = FlatDagScheduler.Graph.buildHeterogeneousChunkNeighborhood(keys, weights, new int[4]);
        assertArrayEquals(new int[]{3, 1, 0, 2}, graph.initialReadyNodes());
    }
}
