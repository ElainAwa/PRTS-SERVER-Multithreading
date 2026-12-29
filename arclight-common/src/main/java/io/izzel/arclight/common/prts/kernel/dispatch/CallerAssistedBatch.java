/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;

/** Joins executor helpers and a caller sharing one work cursor. */
public final class CallerAssistedBatch {
    private CallerAssistedBatch() {
    }

    /** Drains work on the caller even when the executor accepts only a prefix of the helpers. */
    public static void run(Executor executor, int helpers, Runnable drain) {
        CountDownLatch finished = new CountDownLatch(helpers);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Runnable helper = () -> {
            try {
                drain.run();
            } catch (Throwable cause) {
                failure.compareAndSet(null, cause);
            } finally {
                finished.countDown();
            }
        };
        int accepted = 0;
        try {
            if (executor != null) {
                for (; accepted < helpers; accepted++) {
                    try {
                        executor.execute(helper);
                    } catch (RejectedExecutionException rejected) {
                        break;
                    }
                }
            }
            drain.run();
        } finally {
            // The first rejected submission is already part of this unlaunched suffix.
            for (int i = accepted; i < helpers; i++) {
                finished.countDown();
            }
            boolean interrupted = false;
            while (true) {
                try {
                    finished.await();
                    break;
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        Throwable cause = failure.get();
        if (cause instanceof Error error) {
            throw error;
        }
        if (cause instanceof RuntimeException ex) {
            throw ex;
        }
        if (cause != null) {
            throw new RuntimeException(cause);
        }
    }
}
