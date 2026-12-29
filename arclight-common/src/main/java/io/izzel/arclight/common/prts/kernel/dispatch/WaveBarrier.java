/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/**
 * Joins a known number of domain items that can fork additional workers while running.
 *
 * <p>The last item closes admission. Queued drainers may then be ignored, but every writer that
 * entered must leave its context before the host can reuse any arrays. Failures and shutdown
 * close the same boundary even if a dependency chain can no longer reach its final item.
 */
public final class WaveBarrier {
    private static final int CLOSED = Integer.MIN_VALUE;
    private final AtomicInteger remaining;
    private final AtomicInteger writers = new AtomicInteger();
    private final AtomicReference<Throwable> failure = new AtomicReference<>();
    private final CompletableFuture<Void> drained = new CompletableFuture<>();

    public WaveBarrier(int items) {
        if (items <= 0) {
            throw new IllegalArgumentException("expected at least one wave item");
        }
        remaining = new AtomicInteger(items);
    }

    /** Wraps both root drainers and their asynchronously forked successors. */
    public WorkerPool.DropAware guard(Runnable body) {
        return new WorkerPool.DropAware() {
            @Override
            public void run() {
                if (!enter()) {
                    return;
                }
                try {
                    body.run();
                } catch (Throwable cause) {
                    fail(cause);
                } finally {
                    if (writers.decrementAndGet() == CLOSED) {
                        drained.complete(null);
                    }
                }
            }

            @Override
            public void dropped() {
                closeAdmission();
            }
        };
    }

    /** Returns whether the caller may claim more work from its domain queue. */
    public boolean accepting() {
        return writers.get() >= 0;
    }

    /** Accounts for completed items after their effects and dependency updates have been published. */
    public void complete(int items) {
        if (items > 0 && remaining.addAndGet(-items) == 0) {
            closeAdmission();
        }
    }

    /**
     * Runs optional host work and joins the wave even when that work fails.
     *
     * <p>Only the waiting thread invokes the stealer. It may finish items directly without an
     * additional guard since the host cannot return before the callback itself has returned.
     */
    public void awaitAfter(Runnable overlap, boolean deferLifecycle, BooleanSupplier steal, long yieldNanos) {
        if (overlap != null) {
            try {
                overlap.run();
            } catch (Throwable cause) {
                fail(cause);
            }
        }
        if (!drained.isDone()) {
            BooleanSupplier safeSteal = steal == null ? null : () -> {
                try {
                    return accepting() && steal.getAsBoolean();
                } catch (Throwable cause) {
                    fail(cause);
                    return false;
                }
            };
            CooperativeWait.awaitFuture(drained, false, deferLifecycle, safeSteal, yieldNanos, 0L);
        }
        Throwable cause = failure.get();
        if (cause instanceof RuntimeException ex) {
            throw ex;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        if (cause != null) {
            throw new RuntimeException(cause);
        }
        if (remaining.get() != 0) {
            throw new CancellationException("worker pool shut down with unfinished wave items");
        }
    }

    private boolean enter() {
        int active;
        do {
            active = writers.get();
            if (active < 0) {
                return false;
            }
        } while (!writers.compareAndSet(active, active + 1));
        return true;
    }

    private void fail(Throwable cause) {
        failure.compareAndSet(null, cause);
        closeAdmission();
    }

    private void closeAdmission() {
        // The sign bit prevents a late worker entering between a zero count and completion.
        if (writers.getAndUpdate(active -> active | CLOSED) == 0) {
            drained.complete(null);
        }
    }
}
