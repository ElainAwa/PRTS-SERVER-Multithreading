/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.region;

import io.izzel.arclight.common.prts.kernel.dispatch.DispatchReadings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.server.level.ChunkHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class RegionTopologyWiringTest {
    private static final String WORLD = "test:topology";
    private static final long CHUNK = RegionTopology.pack(-11, 21);

    private final CountDownLatch release = new CountDownLatch(1);
    private final WorkerPool pool = WorkerPool.open(new WorkerPool.Spec(1, "topology-test-", 5, 8, 1),
        0, new DispatchReadings(), null);

    @AfterEach
    void close() {
        release.countDown();
        pool.shutdown(true, true, 2_000);
        RegionTopologyWiring.evictWorld(WORLD);
    }

    private void queueEmptyObservation() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        assertTrue(pool.submitFast(() -> {
            started.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertTrue(started.await(3, TimeUnit.SECONDS));
        RegionTopologyWiring.observeChunkHoldersAsync(pool, WORLD, new ChunkHolder[0]);
    }

    private void finishQueuedWork() throws InterruptedException {
        CountDownLatch drained = new CountDownLatch(1);
        assertTrue(pool.submitFast(drained::countDown));
        release.countDown();
        assertTrue(drained.await(3, TimeUnit.SECONDS));
    }

    @Test
    void evictedObserverCannotRecreateTheWorld() throws Exception {
        queueEmptyObservation();
        RegionTopologyWiring.evictWorld(WORLD);
        finishQueuedWork();
        assertNull(RegionTopologyWiring.topology(WORLD));
    }

    @Test
    void reloadedWorldIgnoresOldSnapshots() throws Exception {
        queueEmptyObservation();
        RegionTopologyWiring.evictWorld(WORLD);
        RegionTopologyWiring.observe(WORLD, new long[]{CHUNK});
        finishQueuedWork();
        assertEquals(CHUNK, RegionTopologyWiring.topology(WORLD).regionOf(CHUNK));
    }

    @Test
    void synchronousObservationSupersedesQueuedWork() throws Exception {
        queueEmptyObservation();
        RegionTopologyWiring.observe(WORLD, new long[]{CHUNK});
        finishQueuedWork();
        assertEquals(CHUNK, RegionTopologyWiring.topology(WORLD).regionOf(CHUNK));
    }

    @Test
    void droppingAnObservationDoesNotStrandTheNextPool() throws Exception {
        queueEmptyObservation();
        assertEquals(1, pool.shutdown(true, false, 0).queuedDropped());
        RegionTopologyWiring.observe(WORLD, new long[]{CHUNK});
        WorkerPool replacement = WorkerPool.open(new WorkerPool.Spec(1, "replacement-", 5, 8, 1),
            0, new DispatchReadings(), null);
        try {
            CountDownLatch finished = new CountDownLatch(1);
            RegionTopologyWiring.observeChunkHoldersAsync(replacement, WORLD, new ChunkHolder[0]);
            assertTrue(replacement.submitFast(finished::countDown));
            assertTrue(finished.await(3, TimeUnit.SECONDS));
            assertNull(RegionTopologyWiring.topology(WORLD).regionOf(CHUNK));
        } finally {
            replacement.shutdown(true, true, 2_000);
        }
    }
}
