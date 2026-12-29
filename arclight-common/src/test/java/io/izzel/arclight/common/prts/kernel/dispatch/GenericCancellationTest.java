/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(10)
class GenericCancellationTest {
    @Test
    void fanoutRetainsItsTokenUntilRunningAndDroppedCopiesHaveLeft() throws Exception {
        var pool = open();
        var token = new Token();
        var entered = new CountDownLatch(1);
        var leave = new CountDownLatch(1);
        try {
            int submitted = pool.submitGenericFanout(3, ignored -> {
                entered.countDown();
                leave.await(5, TimeUnit.SECONDS);
            }, token);
            assertEquals(3, submitted);
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            var report = pool.shutdown(true, false, 1);
            assertEquals(2, report.queuedDropped());
            assertTrue(token.cancelled());
            assertEquals(1, report.cancelledInFlight());
            assertEquals(1, pool.stock().tokens());
        } finally {
            leave.countDown();
            assertTrue(pool.shutdown(true, true, 2000).terminated());
            assertEquals(0, pool.stock().tokens());
        }
    }

    @Test
    void badCancellationCallbackCannotStrandOtherQueuedWork() throws Exception {
        var pool = open();
        var entered = new CountDownLatch(1);
        var leave = new CountDownLatch(1);
        var released = new AtomicInteger();
        var token = new Token();
        var bad = new Token() {
            @Override
            public boolean cancel() {
                throw new IllegalStateException("broken cancellation callback");
            }
        };
        try {
            assertTrue(pool.submitFast(() -> {
                entered.countDown();
                try {
                    leave.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            var first = pool.submitHighPriorityGeneric(ignored -> {}, bad);
            var second = pool.submitGeneric(ignored -> {}, token, released::incrementAndGet);
            assertNotNull(first);
            assertNotNull(second);
            var report = pool.shutdown(true, false, 1);
            assertEquals(2, report.queuedDropped());
            assertEquals(1, report.cancelledInFlight());
            assertTrue(token.cancelled());
            assertTrue(first.future().isCancelled());
            assertTrue(second.future().isCancelled());
            assertEquals(1, released.get());
            assertEquals(0, pool.stock().tokens());
        } finally {
            leave.countDown();
            assertTrue(pool.shutdown(true, true, 2000).terminated());
        }
    }

    private static WorkerPool open() {
        return WorkerPool.open(new WorkerPool.Spec(1, "token-test-", 5, 4, 1),
            0, new DispatchReadings(), null);
    }

    private static class Token implements GenericCancel {
        private final AtomicBoolean cancelled = new AtomicBoolean();

        public boolean cancelled() {
            return cancelled.get();
        }

        public boolean cancel() {
            return cancelled.compareAndSet(false, true);
        }
    }
}
