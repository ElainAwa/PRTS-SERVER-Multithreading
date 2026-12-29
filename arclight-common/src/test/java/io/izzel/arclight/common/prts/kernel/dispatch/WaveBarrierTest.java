/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class WaveBarrierTest {
    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void forkFinishesBeforeTheParentRestoresItsContext() throws Exception {
        WaveBarrier wave = new WaveBarrier(2);
        CountDownLatch finished = new CountDownLatch(1);
        CountDownLatch leave = new CountDownLatch(1);
        CountDownLatch joining = new CountDownLatch(1);
        AtomicInteger cleanup = new AtomicInteger();
        var late = wave.guard(() -> fail("empty helper should not enter"));
        Thread.ofPlatform().daemon().start(wave.guard(() -> {
            Thread.ofPlatform().daemon().start(wave.guard(() -> {
                wave.complete(1);
                finished.countDown();
            }));
            wave.complete(1);
            await(leave);
            cleanup.incrementAndGet();
        }));
        var join = new FutureTask<>(() -> {
            wave.awaitAfter(joining::countDown, false, null, 0L);
            return cleanup.get();
        });
        try {
            await(finished);
            Thread.ofPlatform().daemon().start(join);
            await(joining);
            assertThrows(TimeoutException.class, () -> join.get(100, TimeUnit.MILLISECONDS));
            leave.countDown();
            assertEquals(1, join.get(5, TimeUnit.SECONDS));
            late.run();
            late.dropped();
            assertFalse(wave.accepting());
            wave.awaitAfter(null, false, null, 0L);
        } finally {
            leave.countDown();
        }
    }

    @Test
    void overlapFailureClosesAdmissionAndWaitsForAClaimedItem() throws Exception {
        var wave = new WaveBarrier(3);
        var entered = new CountDownLatch(1);
        var leave = new CountDownLatch(1);
        var failing = new CountDownLatch(1);
        var fault = new IllegalStateException("overlap");
        AtomicInteger effects = new AtomicInteger();
        Thread.ofPlatform().daemon().start(wave.guard(() -> {
            entered.countDown();
            await(leave);
            effects.incrementAndGet();
            wave.complete(1);
        }));
        var join = new FutureTask<>(() -> assertThrows(IllegalStateException.class, () ->
            wave.awaitAfter(() -> {
                failing.countDown();
                throw fault;
            }, false, null, 0L)));
        try {
            await(entered);
            Thread.ofPlatform().daemon().start(join);
            await(failing);
            assertThrows(TimeoutException.class, () -> join.get(100, TimeUnit.MILLISECONDS));
            leave.countDown();
            assertSame(fault, join.get(5, TimeUnit.SECONDS));
            wave.guard(effects::incrementAndGet).run();
            assertEquals(1, effects.get());
        } finally {
            leave.countDown();
        }
    }

    @Test
    void droppedForkAndThrowingStealerHaveTerminalStates() {
        var cancelled = new WaveBarrier(2);
        cancelled.guard(() -> {
            cancelled.guard(() -> fail()).dropped();
            cancelled.complete(1);
        }).run();
        assertThrows(CancellationException.class, () -> cancelled.awaitAfter(null, false, null, 0L));

        var fault = new IllegalStateException("worker");
        var failed = new WaveBarrier(1);
        failed.guard(() -> { throw fault; }).run();
        assertSame(fault, assertThrows(IllegalStateException.class, () ->
            failed.awaitAfter(null, false, null, 0L)));
        var stolen = new WaveBarrier(1);
        assertSame(fault, assertThrows(IllegalStateException.class, () ->
            stolen.awaitAfter(null, false, () -> { throw fault; }, 0L)));
    }

    @Test
    void rejectedBatchRunsOneFallbackAndOneHostOverlap() {
        WorkerPool pool = WorkerPool.open(new WorkerPool.Spec(1, "wave-rejection-", 5, 1, 1),
            0, new DispatchReadings(), null);
        CountDownLatch release = new CountDownLatch(1);
        try {
            assertTrue(pool.submitFast(() -> await(release)));
            var wave = new WaveBarrier(4);
            AtomicInteger effects = new AtomicInteger();
            int submitted = pool.submitFastFanout(1, wave.guard(() -> fail()));
            assertEquals(0, submitted);
            wave.awaitAfter(() -> {
                effects.addAndGet(4);
                wave.complete(4);
                effects.incrementAndGet();
            }, false, null, 0L);
            assertEquals(5, effects.get());
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
        }
    }
}
