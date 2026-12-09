/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Priority-aware bounded cold-work dispatcher over an injected shared worker {@link Executor}.
 *
 * <p>Cold chunk generation, light solving, and background save encoding share the process worker
 * pool without creating extra CPU thread pools, while capping concurrent cold tasks so hot 50 ms
 * entity waves always retain CPU headroom. Tasks drain strictly in {@link Priority} order
 * ({@code URGENT -> NEAR -> BACKGROUND}) with FIFO tie-breaking to prevent main-thread chunk wait
 * starvation under heavy pre-generation backlogs.
 */
public final class ChunkColdExecutor {

    /** Scheduling lanes ordered from highest to lowest urgency. */
    public enum Priority {
        URGENT(0),
        NEAR(1),
        BACKGROUND(2);

        final int rank;

        Priority(int rank) {
            this.rank = rank;
        }
    }

    private static final class Entry implements Comparable<Entry> {
        final int rank;
        final long sequence;
        final Runnable task;

        Entry(Priority priority, long sequence, Runnable task) {
            this.rank = priority.rank;
            this.sequence = sequence;
            this.task = task;
        }

        @Override
        public int compareTo(Entry other) {
            int cmp = Integer.compare(this.rank, other.rank);
            return cmp != 0 ? cmp : Long.compare(this.sequence, other.sequence);
        }
    }

    private final Supplier<Executor> executorSupplier;
    private final IntSupplier maxConcurrencySupplier;
    private final int urgentSurge;
    private final PriorityBlockingQueue<Entry> queue = new PriorityBlockingQueue<>();
    private final AtomicLong seq = new AtomicLong();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicLong submitted = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();

    /** Creates a dispatcher backed by a supplied shared executor and dynamic concurrency bound. */
    public ChunkColdExecutor(Supplier<Executor> executorSupplier, IntSupplier maxConcurrencySupplier) {
        this(executorSupplier, maxConcurrencySupplier, 0);
    }

    /** Creates a dispatcher with an extra concurrency surge reserved exclusively for {@link Priority#URGENT} tasks. */
    public ChunkColdExecutor(Supplier<Executor> executorSupplier, IntSupplier maxConcurrencySupplier, int urgentSurge) {
        this.executorSupplier = Objects.requireNonNull(executorSupplier, "executorSupplier");
        this.maxConcurrencySupplier = Objects.requireNonNull(maxConcurrencySupplier, "maxConcurrencySupplier");
        this.urgentSurge = Math.max(0, urgentSurge);
    }

    /** Creates a dispatcher over a fixed executor and concurrency cap. */
    public ChunkColdExecutor(Executor executor, int maxConcurrency) {
        this(() -> executor, () -> Math.max(1, maxConcurrency), 0);
        Objects.requireNonNull(executor, "executor");
    }

    /** Submits one cold task into the named priority lane; never blocks the caller thread. */
    public boolean submit(Priority priority, Runnable task) {
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(task, "task");
        Executor backing = executorSupplier.get();
        if (backing == null || isUnavailable(backing)) {
            return false;
        }
        queue.offer(new Entry(priority, seq.incrementAndGet(), task));
        submitted.incrementAndGet();
        pump(backing);
        return true;
    }

    /** Returns true when at least one cold concurrency slot is immediately free. */
    public boolean hasFreeSlot() {
        Executor backing = executorSupplier.get();
        if (backing == null || isUnavailable(backing)) {
            return false;
        }
        return inFlight.get() < Math.max(1, maxConcurrencySupplier.getAsInt());
    }

    /** Drains all remaining queued tasks inline during shutdown so no caller future can stall. */
    public void drainInline() {
        Entry next;
        while ((next = queue.poll()) != null) {
            try {
                next.task.run();
                completed.incrementAndGet();
            } catch (Throwable ignored) {
                failed.incrementAndGet();
            }
        }
    }

    private static boolean isUnavailable(Executor backing) {
        return backing instanceof ExecutorService service && (service.isShutdown() || service.isTerminated());
    }

    private void pump(Executor backing) {
        int cap = Math.max(1, maxConcurrencySupplier.getAsInt());
        while (true) {
            Entry head = queue.peek();
            if (head == null) {
                return;
            }
            int effectiveCap = head.rank == Priority.URGENT.rank ? cap + urgentSurge : cap;
            int active = inFlight.get();
            if (active >= effectiveCap) {
                return;
            }
            Entry next = queue.poll();
            if (next == null) {
                return;
            }
            int nextCap = next.rank == Priority.URGENT.rank ? cap + urgentSurge : cap;
            if (active >= nextCap) {
                queue.offer(next);
                return;
            }
            if (!inFlight.compareAndSet(active, active + 1)) {
                queue.offer(next);
                continue;
            }
            try {
                backing.execute(() -> runEntry(next));
            } catch (Throwable rejected) {
                // Backing pool closed concurrently: execute inline so futures never hang at stop.
                runEntryInlineAfterReject(next);
                return;
            }
        }
    }

    private void runEntryInlineAfterReject(Entry entry) {
        try {
            entry.task.run();
            completed.incrementAndGet();
        } catch (Throwable ignored) {
            failed.incrementAndGet();
        } finally {
            inFlight.decrementAndGet();
        }
    }

    private void runEntry(Entry entry) {
        try {
            entry.task.run();
            completed.incrementAndGet();
        } catch (Throwable ignored) {
            failed.incrementAndGet();
        } finally {
            inFlight.decrementAndGet();
            Executor backing = executorSupplier.get();
            if (backing != null && !isUnavailable(backing)) {
                pump(backing);
            } else {
                drainInline();
            }
        }
    }

    /** Derives the default cold concurrency budget from total worker count, reserving >=40% for hot waves. */
    public static int defaultColdCap(int totalWorkers) {
        int workers = Math.max(1, totalWorkers);
        return workers <= 2 ? 1 : Math.max(1, (workers * 3) / 5);
    }

    public int inFlight() {
        return inFlight.get();
    }

    public int queued() {
        return queue.size();
    }

    public long submitted() {
        return submitted.get();
    }

    public long completed() {
        return completed.get();
    }

    public long failed() {
        return failed.get();
    }
}
