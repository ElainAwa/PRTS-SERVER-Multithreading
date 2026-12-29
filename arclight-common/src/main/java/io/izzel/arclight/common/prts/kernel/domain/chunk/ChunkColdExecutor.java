/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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

    private static final Logger LOGGER = LoggerFactory.getLogger("PRTS-ChunkCold");
    private static final int LOW_PRIORITY_BATCH_LIMIT = 4;
    private static final int URGENT_THREAD_PRIORITY = 3;
    private static final int NORMAL_THREAD_PRIORITY = 2;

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
        final int score;
        final long sequence;
        final Runnable task;

        Entry(Priority priority, int score, long sequence, Runnable task) {
            this.rank = priority.rank;
            this.score = score;
            this.sequence = sequence;
            this.task = task;
        }

        @Override
        public int compareTo(Entry other) {
            int cmp = Integer.compare(this.rank, other.rank);
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(this.score, other.score);
            return cmp != 0 ? cmp : Long.compare(this.sequence, other.sequence);
        }
    }

    private final Supplier<Executor> executorSupplier;
    private final IntSupplier maxConcurrencySupplier;
    private final int urgentSurge;
    private final boolean lowPriority;
    private final PriorityBlockingQueue<Entry> urgentQueue = new PriorityBlockingQueue<>();
    private final PriorityBlockingQueue<Entry> normalQueue = new PriorityBlockingQueue<>();
    private final AtomicLong seq = new AtomicLong();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger urgentQueued = new AtomicInteger();
    private final AtomicInteger normalQueued = new AtomicInteger();
    private final AtomicLong submitted = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();

    /** Creates a dispatcher backed by a supplied shared executor and dynamic concurrency bound. */
    public ChunkColdExecutor(Supplier<Executor> executorSupplier, IntSupplier maxConcurrencySupplier) {
        this(executorSupplier, maxConcurrencySupplier, 0, false);
    }

    /** Creates a dispatcher with an extra concurrency surge reserved exclusively for {@link Priority#URGENT} tasks. */
    public ChunkColdExecutor(Supplier<Executor> executorSupplier, IntSupplier maxConcurrencySupplier, int urgentSurge) {
        this(executorSupplier, maxConcurrencySupplier, urgentSurge, false);
    }

    /** Creates a dispatcher with urgent surge slots and optional low-priority thread isolation. */
    public ChunkColdExecutor(Supplier<Executor> executorSupplier, IntSupplier maxConcurrencySupplier,
                             int urgentSurge, boolean lowPriority) {
        this.executorSupplier = Objects.requireNonNull(executorSupplier, "executorSupplier");
        this.maxConcurrencySupplier = Objects.requireNonNull(maxConcurrencySupplier, "maxConcurrencySupplier");
        this.urgentSurge = Math.max(0, urgentSurge);
        this.lowPriority = lowPriority;
    }

    /** Creates a dispatcher over a fixed executor and concurrency cap. */
    public ChunkColdExecutor(Executor executor, int maxConcurrency) {
        this(() -> executor, () -> Math.max(1, maxConcurrency), 0, false);
        Objects.requireNonNull(executor, "executor");
    }

    /** Submits one cold task into the named priority lane; never blocks the caller thread. */
    public boolean submit(Priority priority, Runnable task) {
        return submit(priority, 0, task);
    }

    /** Submits one cold task into the named priority lane ordered by ascending directional score. */
    public boolean submit(Priority priority, int score, Runnable task) {
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(task, "task");
        Executor backing = executorSupplier.get();
        if (backing == null || isUnavailable(backing)) {
            return false;
        }
        Entry entry = new Entry(priority, score, seq.incrementAndGet(), task);
        if (priority == Priority.URGENT) {
            urgentQueue.offer(entry);
            urgentQueued.incrementAndGet();
        } else {
            normalQueue.offer(entry);
            normalQueued.incrementAndGet();
        }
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
        while ((next = pollUrgent()) != null || (next = pollNormal()) != null) {
            try {
                next.task.run();
                completed.incrementAndGet();
            } catch (Throwable ignored) {
                failed.incrementAndGet();
            }
        }
    }

    private Entry pollUrgent() {
        Entry entry = urgentQueue.poll();
        if (entry != null) {
            urgentQueued.decrementAndGet();
        }
        return entry;
    }

    private Entry pollNormal() {
        Entry entry = normalQueue.poll();
        if (entry != null) {
            normalQueued.decrementAndGet();
        }
        return entry;
    }

    private static boolean isUnavailable(Executor backing) {
        return backing instanceof ExecutorService service && (service.isShutdown() || service.isTerminated());
    }

    private void pump(Executor backing) {
        int cap = Math.max(1, maxConcurrencySupplier.getAsInt());
        int surgeCap = cap + urgentSurge;
        while (true) {
            int active = inFlight.get();
            boolean hasUrgent = urgentQueued.get() > 0;
            boolean hasNormal = normalQueued.get() > 0;
            if (!hasUrgent && !hasNormal) {
                return;
            }
            boolean canRunUrgent = hasUrgent && active < surgeCap;
            boolean canRunNormal = hasNormal && active < cap;
            if (!canRunUrgent && !canRunNormal) {
                return;
            }
            if (!inFlight.compareAndSet(active, active + 1)) {
                continue;
            }
            Entry next = null;
            if (canRunUrgent) {
                next = pollUrgent();
            }
            if (next == null && active < cap) {
                next = pollNormal();
            }
            if (next == null) {
                inFlight.decrementAndGet();
                if (urgentQueue.isEmpty() && normalQueue.isEmpty()) {
                    return;
                }
                Thread.onSpinWait();
                continue;
            }
            final Entry work = next;
            try {
                backing.execute(() -> runEntry(work));
            } catch (Throwable rejected) {
                // Rejection produces no completion callback. Keep pumping after the inline
                // fallback so the last active slot cannot strand an already accepted backlog.
                runEntryInlineAfterReject(work);
            }
        }
    }

    private void runEntryInlineAfterReject(Entry entry) {
        try {
            entry.task.run();
            completed.incrementAndGet();
        } catch (Throwable thrown) {
            failed.incrementAndGet();
            LOGGER.error("ChunkColdExecutor inline task failed", thrown);
        } finally {
            inFlight.decrementAndGet();
        }
    }

    private static boolean isProtectedThread(Thread current) {
        if (current instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread) {
            return true;
        }
        if ("Server thread".equals(current.getName())) {
            return true;
        }
        return io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand.isPrimaryHostThread();
    }

    private static int targetPriorityFor(Entry entry) {
        return entry.rank == Priority.URGENT.rank ? URGENT_THREAD_PRIORITY : NORMAL_THREAD_PRIORITY;
    }

    private Entry pollNextWithinBudget() {
        int cap = Math.max(1, maxConcurrencySupplier.getAsInt());
        int surgeCap = cap + urgentSurge;
        int active = inFlight.get();
        if (active <= surgeCap && urgentQueued.get() > 0) {
            Entry urgent = pollUrgent();
            if (urgent != null) {
                return urgent;
            }
        }
        if (active <= cap && normalQueued.get() > 0) {
            return pollNormal();
        }
        return null;
    }

    private void runEntry(Entry entry) {
        Thread current = Thread.currentThread();
        boolean adjustPriority = lowPriority && !isProtectedThread(current);
        int savedPriority = adjustPriority ? current.getPriority() : -1;
        int appliedPriority = savedPriority;
        try {
            Entry currentEntry = entry;
            int ran = 0;
            while (currentEntry != null) {
                if (adjustPriority) {
                    int desired = targetPriorityFor(currentEntry);
                    if (appliedPriority != desired) {
                        try {
                            current.setPriority(desired);
                            appliedPriority = desired;
                        } catch (SecurityException ignored) {
                            adjustPriority = false;
                        }
                    }
                }
                try {
                    currentEntry.task.run();
                    completed.incrementAndGet();
                } catch (Throwable thrown) {
                    failed.incrementAndGet();
                    LOGGER.error("ChunkColdExecutor task failed", thrown);
                }
                ran++;
                if (!lowPriority || ran >= LOW_PRIORITY_BATCH_LIMIT) {
                    break;
                }
                currentEntry = pollNextWithinBudget();
            }
        } finally {
            if (adjustPriority && appliedPriority != savedPriority) {
                try {
                    current.setPriority(savedPriority);
                } catch (SecurityException ignored) {
                }
            }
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
        return Math.max(0, urgentQueued.get() + normalQueued.get());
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
