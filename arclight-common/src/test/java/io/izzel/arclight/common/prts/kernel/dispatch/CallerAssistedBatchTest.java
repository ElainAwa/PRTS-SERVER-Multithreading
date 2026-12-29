/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class CallerAssistedBatchTest {
    @Test
    void rejectedSuffixCannotReleaseAnAcceptedWriter() throws Exception {
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch callerDone = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger submissions = new AtomicInteger();
        Executor executor = task -> {
            if (submissions.getAndIncrement() != 0) {
                throw new RejectedExecutionException();
            }
            Thread.ofPlatform().daemon().start(task);
        };
        FutureTask<Boolean> run = new FutureTask<>(() -> {
            Thread caller = Thread.currentThread();
            CallerAssistedBatch.run(executor, 2, () -> {
                if (Thread.currentThread() == caller) {
                    caller.interrupt();
                    callerDone.countDown();
                    return;
                }
                writing.countDown();
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
            return caller.isInterrupted();
        });
        try {
            Thread.ofPlatform().daemon().start(run);
            assertTrue(writing.await(3, TimeUnit.SECONDS));
            assertTrue(callerDone.await(3, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> run.get(150, TimeUnit.MILLISECONDS));
        } finally {
            release.countDown();
        }
        assertTrue(run.get(3, TimeUnit.SECONDS));
    }

    @Test
    void rejectedPoolLeavesWorkWithCaller() {
        AtomicInteger calls = new AtomicInteger();
        CallerAssistedBatch.run(task -> { throw new RejectedExecutionException(); }, 3, calls::incrementAndGet);
        assertEquals(1, calls.get());
    }
}
