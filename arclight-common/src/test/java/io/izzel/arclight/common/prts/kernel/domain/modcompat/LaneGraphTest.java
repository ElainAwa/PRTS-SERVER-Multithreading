/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.dispatch.DispatchReadings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.PreparedWave;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.SuperIsland;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class LaneGraphTest {
    @Test
    void threeBuildersPreserveOrderedEdgesAndInvalidateReorderedGraphs() {
        Random random = new Random(836);
        for (int round = 0; round < 128; round++) {
            int n = round % 64 + 1;
            SuperIsland[] islands = new SuperIsland[n];
            int[] order = new int[n];
            for (int i = 0; i < n; i++) {
                var footprint = new LongOpenHashSet();
                int extent = round % 5 == 0 ? 3 : 35;
                int size = round % 7 == 0 && i == 0 ? 550 : random.nextInt(7);
                for (int j = 0; j < size; j++) {
                    footprint.add(ChunkPos.asLong(random.nextInt(extent) - 4, random.nextInt(extent) - 11));
                }
                if (i % 6 == 0) {
                    footprint.add(0L);
                }
                islands[i] = new SuperIsland(i, List.of(), new String[]{"lane" + i}, footprint,
                    "test", "test", ModDomain.Tier.L1_LANE);
                order[i] = i;
            }
            var wave = new PreparedWave("test", islands, null, false, n);
            var original = wave.laneGraph(order);
            checkEdges(wave, null, order);
            for (int i = n - 1; i > 0; i--) {
                int j = random.nextInt(i);
                int tmp = order[i];
                order[i] = order[j];
                order[j] = tmp;
            }
            var graph = wave.laneGraph(order);
            if (n > 1) {
                assertNotSame(original, graph);
            }
            assertSame(graph, wave.laneGraph(order.clone()));
            checkEdges(wave, order, order);
        }
    }

    private static void checkEdges(PreparedWave wave, int[] order, int[] indices) {
        IntArrayList from = new IntArrayList();
        IntArrayList to = new IntArrayList();
        int offset = 137;
        wave.appendLaneConflictEdges(order, offset, from, to);
        var graph = wave.laneGraph(indices);
        int edge = 0;
        for (int a = 0; a < indices.length; a++) {
            assertEquals(edge, graph.edgeStart(a));
            var first = wave.islands()[indices[a]].footprintChunks();
            for (int b = a + 1; b < indices.length; b++) {
                var second = wave.islands()[indices[b]].footprintChunks();
                if (ModTopologyWaveRuntime.footprintsOverlapWithinOne(first, second)) {
                    assertEquals(a + offset, from.getInt(edge));
                    assertEquals(b + offset, to.getInt(edge));
                    assertEquals(b, graph.edgeTarget(edge++));
                }
            }
            assertEquals(edge, graph.edgeEnd(a));
        }
        assertEquals(edge, from.size());
        assertEquals(edge, to.size());
        assertEquals(edge, graph.edgeCount());
    }

    @Test
    void reusedGraphAdmitsOnlyTheCurrentMask() {
        WorkerPool pool = WorkerPool.open(new WorkerPool.Spec(3, "lane-mask-", 5, 64, 1),
            0, new DispatchReadings(), null);
        int n = 32;
        AtomicIntegerArray hits = new AtomicIntegerArray(n);
        var units = new ArrayList<ModTopologyWaveRuntime.WorkUnit>();
        for (int i = 0; i < n; i++) {
            String key = "lane-mask-" + i;
            int id = i;
            units.add(new ModTopologyWaveRuntime.WorkUnit("test", key, ModDomain.Kind.CENTRAL_HUB,
                ModDomain.Tier.L1_LANE, key, key, new long[]{i}, 0, () -> hits.incrementAndGet(id)));
        }
        try {
            var wave = ModTopologyWaveRuntime.prepareWave("test", units);
            for (int pass = 0; pass < 4; pass++) {
                boolean[] mask = new boolean[n];
                for (int i = 0; i < n; i++) {
                    mask[i] = i % 2 == pass % 2;
                }
                var active = ModTopologyWaveRuntime.launchPreparedWaveAsync(
                    pool, null, ModDomain.Kind.CENTRAL_HUB, wave, false, mask, pass + 1L);
                assertNotNull(active);
                active.awaitAndFinishOnHost();
                for (int i = 0; i < n; i++) {
                    assertEquals((pass + 2 - i % 2) / 2, hits.get(i));
                }
            }
        } finally {
            pool.shutdown(true, true, 1000);
        }
    }
}
