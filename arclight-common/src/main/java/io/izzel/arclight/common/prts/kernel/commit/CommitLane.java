/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One commit lane: a single thread that creates a controller on itself and runs every operation
 * that writes its commit state. The owner submits a call and waits for its answer; the lane is the
 * only thread the controller sees, so the reservation's owner-thread check is satisfied without
 * weakening it. */
public final class CommitLane implements AutoCloseable {

    /** Builds the controller on the lane thread; whatever the controller binds is created there. */
    public interface Factory {
        CommitController create();
    }

    private final ExecutorService executor;
    private final CommitController controller;
    private final Thread thread;

    private CommitLane(ExecutorService executor, CommitController controller, Thread thread) {
        this.executor = executor;
        this.controller = controller;
        this.thread = thread;
    }

    public static CommitLane start(String name, Factory factory) {
        ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
        java.util.concurrent.atomic.AtomicReference<Thread> created =
            new java.util.concurrent.atomic.AtomicReference<>();
        try {
            CommitController controller = executor.submit(() -> {
                created.set(Thread.currentThread());
                return factory.create();
            }).get();
            if (controller == null) {
                throw new IllegalStateException("a commit lane needs a controller");
            }
            return new CommitLane(executor, controller, created.get());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
            throw new IllegalStateException("interrupted while starting a commit lane", interrupted);
        } catch (ExecutionException failed) {
            executor.shutdownNow();
            throw new IllegalStateException("a commit lane could not start", failed.getCause());
        }
    }

    public CommitController controller() {
        return controller;
    }

    /** Moves the reservation's owner to this lane; false while any ticket is still in flight. */
    public boolean bindOwner(CommitReservation reservations) {
        return call(() -> reservations.bindOwnerThread(Thread.currentThread()));
    }

    /** Moves the reservation's owner to another thread; false while any ticket is still in flight. */
    public boolean bindOwner(Thread owner, CommitReservation reservations) {
        return call(() -> reservations.bindOwnerThread(owner));
    }

    /** Whether the caller is already the lane thread: a second hop would deadlock on the queue. */
    boolean onLaneThread() {
        return Thread.currentThread() == thread;
    }

    /** Runs one call on the lane and answers its result. */
    <T> T call(Callable<T> task) {
        try {
            return executor.submit(task).get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for a commit lane",
                interrupted);
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("a commit lane call failed", cause);
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
