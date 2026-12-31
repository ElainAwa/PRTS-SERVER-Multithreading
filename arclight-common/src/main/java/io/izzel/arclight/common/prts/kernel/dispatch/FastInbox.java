/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.concurrent.atomic.AtomicReference;

// A shared FIFO with one linked entry per submission. Consumers claim one copy
// at a time so a single slow callback never owns the rest of a parallel wave.
final class FastInbox {
    private static final VarHandle NEXT;
    private static final VarHandle TASK;
    private static final VarHandle EXTRA;

    static {
        try {
            var lookup = MethodHandles.lookup();
            NEXT = lookup.findVarHandle(Entry.class, "next", Entry.class);
            TASK = lookup.findVarHandle(Entry.class, "task", Runnable.class);
            EXTRA = lookup.findVarHandle(Entry.class, "extra", int.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static final class Entry {
        volatile Entry next;
        volatile Runnable task;
        volatile int extra;

        Entry(Runnable task, int copies) {
            // Linking next publishes both fields to readers.
            TASK.set(this, task);
            EXTRA.set(this, copies - 1);
        }
    }

    private final AtomicReference<Entry> head = new AtomicReference<>(new Entry(null, 1));
    private final AtomicReference<Entry> tail = new AtomicReference<>(head.get());

    void offer(Runnable task, int copies) {
        assert task != null && copies > 0;
        Entry entry = new Entry(task, copies);
        Entry hint = tail.get();
        Entry last = hint;
        while (true) {
            Entry next = last.next;
            if (next == null) {
                if (NEXT.compareAndSet(last, null, entry)) {
                    // Linking publishes the entry. Updating the hint on every
                    // second link avoids another contended CAS per submission.
                    if (last != hint) tail.compareAndSet(hint, entry);
                    return;
                }
            } else if (last != hint && tail.get() != hint) {
                hint = tail.get();
                last = hint;
            } else {
                last = next;
            }
        }
    }

    Runnable poll() {
        while (true) {
            Entry before = head.get();
            Entry first = before.next;
            if (first == null) return null;
            // Read the payload before claiming. The final consumer clears the new
            // sentinel so an idle pool never retains the most recent callback.
            Runnable task = first.task;
            // Extra copies are monotonic. Only the transition to zero enables
            // the head CAS, which claims the final copy and exposes the next batch.
            int extra = first.extra;
            if (extra > 0) {
                if (EXTRA.compareAndSet(first, extra, extra - 1)) return task;
            } else if (head.compareAndSet(before, first)) {
                TASK.setRelease(first, null);
                return task;
            }
        }
    }
}
