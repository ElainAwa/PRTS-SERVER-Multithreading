/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.dispatch.DispatchReadings;
import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class DeferredLaneTest {
    @Test
    void rejectedSingleIslandMustReacquireItsLane() {
        checkContention(1);
    }

    @Test
    void rejectedIndependentIslandsMustReacquireTheirLanes() {
        checkContention(2);
    }

    @Test
    void blockedMultiKeyTaskYieldsToAnotherLaneWithoutHoldingAPrefix() {
        var queue = new ModLaneCoordinator.DeferredQueue();
        String a = "test:multiA", b = "test:multiB";
        AtomicInteger effects = new AtomicInteger();
        var fault = new IllegalStateException("deferred failure");
        queue.add(new String[]{b, a, a}, () -> {
            assertFalse(ModLaneCoordinator.tryAcquire(a));
            assertFalse(ModLaneCoordinator.tryAcquire(b));
            throw fault;
        });
        queue.add(new String[]{a}, effects::incrementAndGet);
        assertTrue(ModLaneCoordinator.tryAcquire(b));
        try {
            assertFalse(queue.tryRunOne());
            assertTrue(queue.tryRunOne());
            assertEquals(1, effects.get());
        } finally {
            ModLaneCoordinator.release(b);
        }
        assertSame(fault, assertThrows(IllegalStateException.class, queue::tryRunOne));
        assertTrue(queue.isEmpty());
        assertTrue(ModLaneCoordinator.tryAcquire(a));
        assertTrue(ModLaneCoordinator.tryAcquire(b));
        ModLaneCoordinator.release(a);
        ModLaneCoordinator.release(b);
    }

    @Test
    void cancellationCanDropBlockedNodeWithoutRunningTheBody() {
        String key = "test:cancel";
        var queue = new ModLaneCoordinator.DeferredQueue();
        var graph = FlatDagScheduler.Graph.build(
            1, new int[0], new int[0], 0);
        var exec = FlatDagScheduler.launchAsync(
            null, graph, node -> fail(), (pool, node, body) -> {
                queue.add(new String[]{key}, body);
                return true;
            }, 1);
        assertTrue(ModLaneCoordinator.tryAcquire(key));
        try {
            exec.cancelUnstartedAndReleaseGates();
            assertTrue(queue.discardOne());
            assertTrue(exec.isDone());
            exec.await(false, false);
            assertFalse(ModLaneCoordinator.tryAcquire(key));
        } finally {
            ModLaneCoordinator.release(key);
        }
    }

    @Test
    void tailStealerObservesTheSameSafePointMaskAsWorkers() {
        WorkerPool pool = WorkerPool.open(new WorkerPool.Spec(1, "mask-test-", 5, 2, 1),
            0, new DispatchReadings(), null);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger effects = new AtomicInteger();
        try {
            assertTrue(pool.submitFast(() -> {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            var unit = new ModTopologyWaveRuntime.WorkUnit("test", "bounded", ModDomain.Kind.CENTRAL_HUB,
                ModDomain.Tier.L2_REGION, "cell:test", "", new long[]{12L}, 0, effects::incrementAndGet);
            var prepared = ModTopologyWaveRuntime.prepareWave("test", java.util.List.of(unit));
            var active = ModTopologyWaveRuntime.launchPreparedWaveAsync(
                pool, null, ModDomain.Kind.CENTRAL_HUB, prepared, false, new boolean[]{false}, 1L);
            assertNotNull(active);
            active.tryStealTailOnHost();
            active.awaitAndFinishOnHost();
            assertEquals(0, effects.get());
            assertTrue(active.future().isDone());
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
        }
    }

    @Test
    void unifiedEntityDagReacquiresRejectedKeyAndFlushesAfterAdjacentCluster() {
        WorkerPool pool = WorkerPool.open(new WorkerPool.Spec(1, "unified-lane-", 5, 1, 1),
            0, new DispatchReadings(), null);
        CountDownLatch release = new CountDownLatch(1);
        String key = "test:unified";
        ConcurrentLinkedQueue<String> trace = new ConcurrentLinkedQueue<>();
        try {
            assertTrue(pool.submitFast(() -> {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            var lane = ModTopologyWaveRuntime.prepareWave("test", List.of(new ModTopologyWaveRuntime.WorkUnit(
                "test", key, ModDomain.Kind.ENTITY, ModDomain.Tier.L1_LANE, key, key, new long[]{0L}, 0, () -> {
                    if (ModLaneCoordinator.tryAcquire(key)) {
                        trace.add("unprotected");
                        ModLaneCoordinator.release(key);
                    }
                    trace.add("lane");
                    ModWaveScope.current().deferPostAction(() -> trace.add("flush"));
                })));
            var active = ModTopologyWaveRuntime.launchUnifiedEntityDagAsync(
                pool, null, null, lane, false, null, null, 1L, 1, new long[][]{{1L, 0L}},
                new ModTopologyWaveRuntime.UnifiedEntityClusterCallbacks() {
                    @Override
                    public void runCluster(int clusterIdx) {
                        trace.add("cluster-" + clusterIdx);
                    }

                    @Override
                    public void onModIslandComplete(boolean isLane, int index, boolean pending) {
                        trace.add("pending-" + pending);
                    }
                });
            assertNotNull(active);
            assertTrue(ModLaneCoordinator.tryAcquire(key));
            try {
                assertFalse(active.tryStealTailOnHost());
                assertTrue(trace.isEmpty());
            } finally {
                ModLaneCoordinator.release(key);
            }
            active.awaitAndFinishOnHost();
            assertEquals(List.of("lane", "pending-true", "cluster-0", "flush"), List.copyOf(trace));
            assertTrue(active.isDone());
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1_000);
            ModLaneCoordinator.resetForTests();
        }
    }

    private static void checkContention(int count) {
        WorkerPool pool = WorkerPool.open(new WorkerPool.Spec(1, "lane-test-", 5, 1, 1),
            0, new DispatchReadings(), null);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger ran = new AtomicInteger();
        AtomicInteger unprotected = new AtomicInteger();
        try {
            assertTrue(pool.submitFast(() -> {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            var units = new ArrayList<ModTopologyWaveRuntime.WorkUnit>();
            for (int i = 0; i < count; i++) {
                String key = "test:rejected:" + i;
                units.add(new ModTopologyWaveRuntime.WorkUnit("test", "group" + i, ModDomain.Kind.CENTRAL_HUB,
                    ModDomain.Tier.L1_LANE, key, key, new long[]{i * 16L}, 0, () -> {
                        ran.incrementAndGet();
                        if (ModLaneCoordinator.tryAcquire(key)) {
                            unprotected.incrementAndGet();
                            ModLaneCoordinator.release(key);
                        }
                    }));
            }
            var prepared = ModTopologyWaveRuntime.prepareWave("test", units);
            var active = ModTopologyWaveRuntime.launchPreparedWaveAsync(
                pool, null, ModDomain.Kind.CENTRAL_HUB, prepared, false);
            assertNotNull(active);
            for (var unit : units) {
                assertTrue(ModLaneCoordinator.tryAcquire(unit.processMutexKey()));
            }
            try {
                assertFalse(active.isDone());
                assertFalse(active.future().isDone());
                assertFalse(active.tryStealTailOnHost());
                assertEquals(0, ran.get());
            } finally {
                for (var unit : units) {
                    ModLaneCoordinator.release(unit.processMutexKey());
                }
            }
            active.awaitAndFinishOnHost();
            assertTrue(active.future().isDone());
            active.future().join();
            assertEquals(count, ran.get());
            assertEquals(0, unprotected.get());
            for (var unit : units) {
                assertTrue(ModLaneCoordinator.tryAcquire(unit.processMutexKey()));
                ModLaneCoordinator.release(unit.processMutexKey());
            }
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
            ModLaneCoordinator.resetForTests();
        }
    }
}
