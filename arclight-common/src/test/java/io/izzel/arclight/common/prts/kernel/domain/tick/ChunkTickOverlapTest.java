/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.tick;

import io.izzel.arclight.common.prts.kernel.dispatch.DispatchReadings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.BroadcastSnapshot;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.PendingBroadcast;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.AbstractList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class ChunkTickOverlapTest {
    private static WorkerPool open() {
        return WorkerPool.open(new WorkerPool.Spec(2, "broadcast-", 5, 8, 1), 0, new DispatchReadings(), null);
    }

    private static BroadcastSnapshot snapshot() {
        return new BroadcastSnapshot(null, null, null, null, List.of(), List.of(), null, null);
    }

    @Test
    void preparedSendIsNotRepeatedAfterAnException() {
        AtomicInteger calls = new AtomicInteger();
        var error = new IllegalStateException();
        assertSame(error, assertThrows(IllegalStateException.class, () -> {
            try (var batch = new PendingBroadcast(() -> {
                calls.incrementAndGet();
                throw error;
            }, () -> fail())) {
                batch.run();
            }
        }));
        assertEquals(1, calls.get());
    }

    @Test
    void failedSpawnStillJoinsPreparedPacketsAndKeepsTheFirstFailure() {
        var spawn = new IllegalArgumentException("spawn");
        var packet = new IllegalStateException("packet");
        assertSame(spawn, assertThrows(IllegalArgumentException.class, () -> {
            try (var batch = new PendingBroadcast(() -> { throw packet; }, () -> fail())) {
                throw spawn;
            }
        }));
        assertArrayEquals(new Throwable[]{packet}, spawn.getSuppressed());
        var late = new PendingBroadcast(null, () -> fail());
        late.close();
    }

    @Test
    void shutdownDropsPendingPacketBuildersWithoutHangingTheSender() throws Exception {
        WorkerPool pool = open();
        CountDownLatch occupied = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        try {
            assertEquals(2, pool.submitFastFanout(2, () -> {
                occupied.countDown();
                await(release);
            }));
            assertTrue(occupied.await(3, TimeUnit.SECONDS));
            var handle = TickParallelRuntime.startBroadcastPacketsAsync(pool, Collections.nCopies(16, snapshot()));
            assertFalse(handle.isDone());
            pool.shutdown(true, false, 0);
            assertTrue(handle.isDone());
            assertThrows(CancellationException.class, handle::await);
        } finally {
            release.countDown();
            pool.shutdown(true, true, 2_000);
        }
    }

    @Test
    void packetFailureWaitsForOtherBuildersAndKeepsIndependentSlices() throws Exception {
        WorkerPool pool = open();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger tail = new AtomicInteger();
        var failure = new IllegalStateException("encode");
        try {
            var handle = TickParallelRuntime.startBroadcastPacketsAsync(pool, new AbstractList<>() {
                @Override
                public int size() {
                    return 8;
                }

                @Override
                public BroadcastSnapshot get(int index) {
                    if (index == 0) {
                        throw failure;
                    }
                    if (index == 2) {
                        started.countDown();
                        await(release);
                    }
                    if (index >= 4) {
                        tail.incrementAndGet();
                    }
                    return snapshot();
                }
            });
            assertTrue(started.await(3, TimeUnit.SECONDS));
            assertFalse(handle.isDone());
            release.countDown();
            assertSame(failure, assertThrows(IllegalStateException.class, handle::await));
            assertEquals(4, tail.get());
            assertTrue(handle.isDone());
        } finally {
            release.countDown();
            pool.shutdown(true, true, 2_000);
        }
    }

    @Test
    void nestedPacketBuildersCanFinishOnTheirWaitingWorkers() throws Exception {
        WorkerPool pool = open();
        CountDownLatch ready = new CountDownLatch(2);
        try {
            var packets = Collections.nCopies(16, snapshot());
            var a = new FutureTask<Void>(() -> {
                ready.countDown();
                await(ready);
                TickParallelRuntime.buildBroadcastPacketsParallel(pool, packets);
                return null;
            });
            var b = new FutureTask<Void>(() -> {
                ready.countDown();
                await(ready);
                TickParallelRuntime.buildBroadcastPacketsParallel(pool, packets);
                return null;
            });
            assertTrue(pool.submitFast(a));
            assertTrue(pool.submitFast(b));
            a.get(5, TimeUnit.SECONDS);
            b.get(5, TimeUnit.SECONDS);
        } finally {
            pool.shutdown(true, true, 2_000);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
