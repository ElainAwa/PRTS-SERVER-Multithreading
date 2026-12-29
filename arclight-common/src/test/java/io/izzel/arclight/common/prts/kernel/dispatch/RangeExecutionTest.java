/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class RangeExecutionTest {
    private static WorkerPool singleWorker(int capacity) {
        return WorkerPool.open(new WorkerPool.Spec(1, "fixed-range-test-", 5, capacity, 1),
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
    void failingOverlapCannotFinishBeforeAClaimedWriter() throws Exception {
        WorkerPool pool = singleWorker(4);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch aborted = new CountDownLatch(1);
        AtomicInteger writes = new AtomicInteger();
        var cause = new IllegalStateException("host overlap");
        try {
            var wave = pool.launchRanges(73, 4, 1, (from, to) -> {
                started.countDown();
                await(release);
                writes.incrementAndGet();
            });
            await(started);
            assertTrue(wave.future().cancel(false));
            assertFalse(wave.isDone());
            var call = new FutureTask<>(() -> assertThrows(IllegalStateException.class, () ->
                wave.awaitAfter(() -> {
                    aborted.countDown();
                    throw cause;
                }, true, null, 0L)));
            Thread.ofPlatform().daemon().start(call);
            await(aborted);
            assertThrows(TimeoutException.class, () -> call.get(100, TimeUnit.MILLISECONDS));
            assertFalse(wave.future().isDone());
            release.countDown();
            assertSame(cause, call.get(5, TimeUnit.SECONDS));
            assertEquals(1, writes.get());
            assertTrue(wave.future().isCompletedExceptionally());
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
        }
    }

    @Test
    void partialAndZeroAdmissionPreserveSliceBoundariesAndNestedProgress() throws Exception {
        for (int cap : new int[]{1, 2}) {
            WorkerPool pool = singleWorker(cap);
            AtomicIntegerArray visited = new AtomicIntegerArray(193);
            AtomicInteger overlaps = new AtomicInteger();
            try {
                var call = new FutureTask<Void>(() -> {
                    var wave = pool.launchRanges(193, 4, 10, (from, to) -> {
                        assertEquals(0, from % 4);
                        assertEquals(Math.min(193, from + 4), to);
                        for (int i = from; i < to; i++) {
                            visited.incrementAndGet(i);
                        }
                    });
                    assertEquals(cap - 1, wave.submitted());
                    wave.awaitAfter(overlaps::incrementAndGet, false, wave::tryRunOne, 0L);
                    return null;
                });
                assertTrue(pool.submitFast(call));
                call.get(5, TimeUnit.SECONDS);
                assertEquals(1, overlaps.get());
                for (int i = 0; i < visited.length(); i++) {
                    assertEquals(1, visited.get(i));
                }
            } finally {
                pool.shutdown(true, true, 1000);
            }
        }
    }

    @Test
    void continuousReadRequestsCannotStarveTheOnlyStealer() throws Exception {
        var pending = new CompletableFuture<Void>();
        AtomicInteger calls = new AtomicInteger();
        boolean primary = CooperativeWait.isPrimaryHostThread();
        var field = CooperativeWait.class.getDeclaredField(primary ? "hostPump" : "workerPump");
        field.setAccessible(true);
        Object previous = field.get(null);
        try {
            field.set(null, (java.util.function.BooleanSupplier) () -> {
                if (calls.incrementAndGet() == 1024) {
                    pending.completeExceptionally(new AssertionError("stealer starved"));
                }
                return true;
            });
            CooperativeWait.awaitFuture(pending, true, false, () -> pending.complete(null));
            assertTrue(calls.get() > 1 && calls.get() < 1024);
        } finally {
            field.set(null, previous);
        }
    }

    @Test
    void supportFailureDoesNotSkipTheRestOfTheJoin() {
        var failure = new IllegalStateException("support");
        var pending = new CompletableFuture<Void>();
        AtomicInteger pumps = new AtomicInteger();
        AtomicInteger depth = new AtomicInteger();
        CooperativeWait.installWaveDeferralHooks(depth::incrementAndGet, depth::decrementAndGet);
        try {
            assertSame(failure, assertThrows(IllegalStateException.class, () ->
                CooperativeWait.awaitFuture(pending, true, true, () -> {
                    if (pumps.incrementAndGet() == 1) {
                        throw failure;
                    }
                    pending.complete(null);
                    return true;
                })));
            assertTrue(pending.isDone());
            assertEquals(0, depth.get());
            assertEquals(2, pumps.get());
        } finally {
            CooperativeWait.installWaveDeferralHooks(null, null);
        }
    }

    @Test
    void cleanupBelongsOnlyToAcceptedAndDroppedTasks() {
        WorkerPool pool = singleWorker(2);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        AtomicInteger ran = new AtomicInteger();
        AtomicInteger dropped = new AtomicInteger();
        try {
            assertTrue(pool.submitFast(() -> {
                started.countDown();
                await(release);
            }));
            await(started);
            assertTrue(pool.submitFast(ran::incrementAndGet, dropped::incrementAndGet));
            assertFalse(pool.submitFast(ran::incrementAndGet, dropped::incrementAndGet));
            assertEquals(0, dropped.get());
            assertEquals(1, pool.shutdown(true, false, 1).queuedDropped());
            assertEquals(1, dropped.get());
            assertEquals(0, ran.get());
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
        }
        assertEquals(1, dropped.get());
    }
}
