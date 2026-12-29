/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModLaneCoordinator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class KernelConcurrencyTest {
    private static WorkerPool open(int workers, int capacity) {
        return WorkerPool.open(new WorkerPool.Spec(workers, "kernel-test-", 5, capacity, 1),
            0, new DispatchReadings(), null);
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void rangeFailureDrainsOtherWriters() throws Exception {
        checkFailure(false);
    }

    @Test
    void indexedFailureDrainsOtherWriters() throws Exception {
        checkFailure(true);
    }

    private void checkFailure(boolean indexed) throws Exception {
        WorkerPool pool = open(2, 8);
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch throwing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        RuntimeException expected = new IllegalStateException("slice");
        WorkerPool.RangeTask body = (from, to) -> {
            if (from == 0) {
                writing.countDown();
                await(release);
            } else {
                await(writing);
                throwing.countDown();
                throw expected;
            }
        };
        FutureTask<Throwable> call = new FutureTask<>(() -> {
            try {
                if (indexed) {
                    pool.parallelForIndexed(16, 1, 2, (slot, from, to) -> body.run(from, to));
                } else {
                    pool.parallelFor(16, 1, body);
                }
                return null;
            } catch (Throwable failure) {
                return failure;
            }
        });
        try {
            Thread.ofPlatform().daemon().start(call);
            await(throwing);
            assertThrows(java.util.concurrent.TimeoutException.class, () -> call.get(150, TimeUnit.MILLISECONDS));
            release.countDown();
            assertSame(expected, call.get(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
        }
    }

    @Test
    void interruptedBodyDoesNotDisableOnlyWorker() throws Exception {
        WorkerPool pool = open(1, 4);
        CountDownLatch interrupted = new CountDownLatch(1);
        CountDownLatch next = new CountDownLatch(1);
        try {
            assertTrue(pool.submitFast(() -> {
                Thread.currentThread().interrupt();
                interrupted.countDown();
            }));
            await(interrupted);
            Thread.sleep(100);
            assertTrue(pool.submitFast(() -> {
                if (!Thread.currentThread().isInterrupted()) {
                    next.countDown();
                }
            }));
            assertTrue(next.await(1, TimeUnit.SECONDS));
        } finally {
            pool.shutdown(true, true, 1000);
        }
    }

    @Test
    void saturatedLaneDoesNotRecurseOrStrandWaiters() {
        WorkerPool pool = open(1, 1);
        String key = "test:lane";
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger count = new AtomicInteger();
        try {
            assertTrue(pool.submitFast(() -> await(release)));
            assertTrue(ModLaneCoordinator.tryAcquire(key));
            for (int i = 0; i < 10000; i++) {
                assertTrue(ModLaneCoordinator.submitExclusive(pool, new String[]{key}, count::incrementAndGet, null));
            }
            ModLaneCoordinator.release(key);
            assertEquals(10000, count.get());
            assertTrue(ModLaneCoordinator.tryAcquire(key));
            ModLaneCoordinator.release(key);
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
            ModLaneCoordinator.resetForTests();
        }
    }

    @Test
    void gateCannotConsumeRealDependencyTwice() {
        var graph = FlatDagScheduler.Graph.buildWithGates(4, new int[]{0, 1, 2}, new int[]{1, 2, 3},
            3, new int[]{2});
        var calls = new java.util.ArrayList<Integer>();
        var exec = FlatDagScheduler.launchAsync(null, graph, calls::add, null, 1, new int[]{2});
        exec.releaseGate(2);
        exec.releaseGate(2);
        exec.releaseGate(3);
        exec.await(false, true);
        assertEquals(java.util.List.of(0, 1, 3), calls);
        assertEquals(4, graph.longestPathDepth());
    }

    @Test
    void deepCancellationDoesNotRecurseOrRunGatedBodies() {
        int n = 50000;
        int[] from = new int[n - 1];
        int[] to = new int[n - 1];
        for (int i = 0; i < n - 1; i++) {
            from[i] = i;
            to[i] = i + 1;
        }
        var graph = FlatDagScheduler.Graph.buildWithGates(n, from, to, n - 1, new int[]{0, 0});
        var exec = FlatDagScheduler.launchAsync(null, graph, node -> fail(), (pool, node, body) -> fail(),
            1, new int[]{0});
        exec.cancelUnstartedAndReleaseGates(0);
        exec.await(false, false);
        assertTrue(exec.isDone());
    }

    @Test
    void nestedRangesSurvivePartialAdmission() throws Exception {
        WorkerPool pool = open(2, 3);
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch finished = new CountDownLatch(2);
        AtomicIntegerArray hits = new AtomicIntegerArray(83);
        try {
            assertEquals(2, pool.submitFastFanout(2, () -> {
                started.countDown();
                await(started);
                pool.parallelForIndexed(hits.length(), 1, 2, (slot, from, to) -> {
                    assertTrue(slot >= 0 && slot < 2);
                    for (int i = from; i < to; i++) {
                        hits.incrementAndGet(i);
                    }
                });
                finished.countDown();
            }));
            assertTrue(finished.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < hits.length(); i++) {
                assertEquals(2, hits.get(i));
            }
        } finally {
            pool.shutdown(true, true, 1000);
        }
    }

    @Test
    void shutdownReleasesAcceptedLaneAndQueuedRange() throws Exception {
        WorkerPool pool = open(1, 8);
        CountDownLatch occupied = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger effects = new AtomicInteger();
        AtomicInteger completed = new AtomicInteger();
        String key = "test:shutdown";
        try {
            assertTrue(pool.submitFast(() -> {
                occupied.countDown();
                await(release);
            }));
            await(occupied);
            assertTrue(ModLaneCoordinator.submitExclusive(pool, new String[]{key},
                effects::incrementAndGet, completed::incrementAndGet));
            assertTrue(ModLaneCoordinator.submitExclusive(pool, new String[]{key},
                effects::incrementAndGet, completed::incrementAndGet));
            FutureTask<Void> call = new FutureTask<>(() -> {
                pool.parallelFor(10, 1, (from, to) -> effects.incrementAndGet());
                return null;
            });
            Thread.ofPlatform().daemon().start(call);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (pool.stock().inFlight() < 3 && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertEquals(3, pool.stock().inFlight());
            assertEquals(2, pool.shutdown(true, false, 1).queuedDropped());
            var error = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> call.get(2, TimeUnit.SECONDS));
            assertInstanceOf(java.util.concurrent.CancellationException.class, error.getCause());
            assertEquals(0, effects.get());
            assertEquals(2, completed.get());
            assertTrue(ModLaneCoordinator.tryAcquire(key));
            ModLaneCoordinator.release(key);
        } finally {
            release.countDown();
            assertEquals(0, pool.shutdown(true, true, 1000).remainingInFlight());
        }
    }

    @Test
    void joinDrainsSiblingsAfterFirstFailure() throws Exception {
        var failed = java.util.concurrent.CompletableFuture.<Void>failedFuture(new IllegalStateException());
        var sibling = new java.util.concurrent.CompletableFuture<Void>();
        FutureTask<Void> call = new FutureTask<>(() -> {
            CooperativeWait.joinAll(java.util.List.of(failed, sibling));
            return null;
        });
        Thread.ofPlatform().daemon().start(call);
        try {
            assertThrows(java.util.concurrent.TimeoutException.class, () -> call.get(150, TimeUnit.MILLISECONDS));
        } finally {
            sibling.complete(null);
        }
        var error = assertThrows(java.util.concurrent.ExecutionException.class, () -> call.get(2, TimeUnit.SECONDS));
        assertInstanceOf(java.util.concurrent.CompletionException.class, error.getCause());
    }

    @Test
    void lastRetirementClosesAdmissionAndDropsBothQueues() {
        var pool = open(1, 8);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var released = new AtomicInteger();
        var token = new io.izzel.arclight.common.prts.kernel.generic.GenericCancel() {
            public boolean cancelled() {
                return false;
            }

            public boolean cancel() {
                return false;
            }
        };
        try {
            assertTrue(pool.submitFast(() -> {
                started.countDown();
                await(release);
            }));
            await(started);
            var ranges = pool.launchRanges(4, 1, 1, (from, to) -> fail());
            var generic = pool.submitGeneric(t -> fail(), token, released::incrementAndGet);
            assertNotNull(generic);
            assertFalse(pool.shrink(0));
            assertAll(
                () -> assertFalse(pool.accepting()),
                () -> assertTrue(ranges.future().isCompletedExceptionally()),
                () -> assertTrue(generic.future().isCancelled()),
                () -> assertEquals(1, released.get()),
                () -> assertEquals(0, pool.stock().tokens()));
        } finally {
            release.countDown();
            assertTrue(pool.shutdown(true, true, 1000).terminated());
        }
    }

    @Test
    void retiredWriterIsStillPartOfShutdown() {
        var pool = open(1, 4);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try {
            assertTrue(pool.submitFast(() -> {
                started.countDown();
                await(release);
            }));
            await(started);
            assertFalse(pool.shrink(0));
            var report = pool.shutdown(true, false, 1);
            assertFalse(report.terminated());
            assertEquals(1, report.runningPending());
        } finally {
            release.countDown();
            var report = pool.shutdown(true, true, 1000);
            assertTrue(report.terminated());
            assertEquals(0, report.remainingInFlight());
        }
    }

    @Test
    void partialRetirementLeavesOtherWorkersAvailable() {
        var pool = open(2, 4);
        var ran = new CountDownLatch(1);
        try {
            assertTrue(pool.shrink(0));
            assertEquals(1, pool.alive());
            assertTrue(pool.accepting());
            assertTrue(pool.submitFast(ran::countDown));
            await(ran);
        } finally {
            assertTrue(pool.shutdown(true, true, 1000).terminated());
        }
    }

    @Test
    void sharedTokenRemainsRegisteredUntilLastJobExits() {
        WorkerPool pool = open(2, 4);
        CountDownLatch first = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var token = new io.izzel.arclight.common.prts.kernel.generic.GenericCancel() {
            volatile boolean stopped;

            public boolean cancelled() {
                return stopped;
            }

            public boolean cancel() {
                stopped = true;
                return true;
            }
        };
        try {
            assertNotNull(pool.submitGeneric(t -> await(release), token));
            assertNotNull(pool.submitGeneric(t -> {}, token, first::countDown));
            await(first);
            assertEquals(1, pool.stock().tokens());
            pool.shutdown(true, false, 1);
            assertTrue(token.cancelled());
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
            assertEquals(0, pool.stock().tokens());
        }
    }

    @Test
    void concurrentThievesPreserveTasksThroughRingReuse() throws Exception {
        int count = 50_000;
        WorkStealingDeque<Runnable> deque = new WorkStealingDeque<>(16);
        AtomicIntegerArray seen = new AtomicIntegerArray(count);
        AtomicInteger reused = new AtomicInteger();
        Runnable shared = reused::incrementAndGet;
        CountDownLatch started = new CountDownLatch(4);
        CountDownLatch stolen = new CountDownLatch(1);
        AtomicBoolean stop = new AtomicBoolean();
        var thieves = Executors.newFixedThreadPool(4);
        try {
            var calls = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 4; i++) {
                calls.add(thieves.submit(() -> {
                    started.countDown();
                    while (!stop.get()) {
                        Runnable task = deque.stealTop();
                        if (task != null) {
                            task.run();
                            stolen.countDown();
                        } else {
                            Thread.onSpinWait();
                        }
                    }
                }));
            }
            await(started);
            deque.pushBottom(shared);
            await(stolen);
            for (int i = 0; i < count; i++) {
                int id = i;
                deque.pushBottom(() -> seen.incrementAndGet(id));
                deque.pushBottom(shared);
                Runnable task = deque.popBottom();
                if (task != null) {
                    task.run();
                }
            }
            stop.set(true);
            for (var call : calls) {
                call.get(5, TimeUnit.SECONDS);
            }
            Runnable task;
            while ((task = deque.popBottom()) != null) {
                task.run();
            }
            assertTrue(deque.isEmpty());
            assertEquals(count + 1, reused.get());
            for (int i = 0; i < count; i++) {
                assertEquals(1, seen.get(i));
            }
        } finally {
            stop.set(true);
            thieves.shutdownNow();
        }
    }

    @Test
    void dequeHandlesGrowthAndRepeatedRunnableIdentity() {
        WorkStealingDeque<Runnable> deque = new WorkStealingDeque<>(16);
        Runnable same = () -> {};
        for (int round = 0; round < 300; round++) {
            for (int i = 0; i < 127; i++) {
                deque.pushBottom(same);
            }
            for (int i = 0; i < 127; i++) {
                assertSame(same, i % 2 == 0 ? deque.stealTop() : deque.popBottom());
            }
            assertTrue(deque.isEmpty());
        }
    }
}
