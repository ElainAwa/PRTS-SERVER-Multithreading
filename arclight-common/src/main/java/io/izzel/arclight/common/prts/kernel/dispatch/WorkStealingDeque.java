/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/**
 * Lock-free Chase-Lev work-stealing deque backed by a power-of-two ring buffer and pure JDK
 * {@link VarHandle} ordering. The owning worker pushes and pops LIFO at the bottom without locks;
 * idle sibling workers steal FIFO from the top using a single CAS.
 */
final class WorkStealingDeque<T> {

    // A thief can be suspended after advancing top until the owner wraps the ring.
    // The same Runnable may be resubmitted, so its identity cannot identify the old slot.
    private record Entry<T>(T task) {
    }

    private static final VarHandle TOP;
    private static final VarHandle BOTTOM;
    private static final VarHandle ELEM = MethodHandles.arrayElementVarHandle(Object[].class);

    static {
        try {
            MethodHandles.Lookup l = MethodHandles.lookup();
            TOP = l.findVarHandle(WorkStealingDeque.class, "top", long.class);
            BOTTOM = l.findVarHandle(WorkStealingDeque.class, "bottom", long.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    // Separate top and bottom across cache lines to avoid false sharing between owner and thieves.
    @SuppressWarnings("unused")
    private long p0, p1, p2, p3, p4, p5, p6;
    private volatile long top;
    @SuppressWarnings("unused")
    private long p7, p8, p9, p10, p11, p12, p13;
    private volatile long bottom;
    @SuppressWarnings("unused")
    private long p14, p15, p16, p17, p18, p19, p20;
    private volatile Object[] buffer;

    WorkStealingDeque(int initialCapacity) {
        int cap = 16;
        while (cap < initialCapacity && cap < (1 << 20)) {
            cap <<= 1;
        }
        this.buffer = new Object[cap];
    }

    /** Pushes {@code task} onto the bottom of this deque; called only by the owning worker thread. */
    void pushBottom(T task) {
        long b = (long) BOTTOM.getOpaque(this);
        long t = (long) TOP.getAcquire(this);
        Object[] a = this.buffer;
        if (b - t >= a.length - 1) {
            a = grow(a, b, t);
        }
        ELEM.setRelease(a, (int) (b & (a.length - 1)), new Entry<>(task));
        BOTTOM.setRelease(this, b + 1);
    }

    /** Pops the most recently pushed task LIFO; called only by the owning worker thread. */
    @SuppressWarnings("unchecked")
    T popBottom() {
        long b = (long) BOTTOM.getOpaque(this) - 1;
        Object[] a = this.buffer;
        BOTTOM.setVolatile(this, b);
        long t = (long) TOP.getVolatile(this);
        long size = b - t;
        if (size < 0) {
            BOTTOM.setOpaque(this, t);
            return null;
        }
        int idx = (int) (b & (a.length - 1));
        Entry<T> entry = (Entry<T>) ELEM.getAcquire(a, idx);
        if (size > 0) {
            ELEM.setOpaque(a, idx, null);
            return entry.task();
        }
        if (!TOP.compareAndSet(this, t, t + 1)) {
            entry = null;
        } else {
            ELEM.setOpaque(a, idx, null);
        }
        BOTTOM.setOpaque(this, t + 1);
        return entry == null ? null : entry.task();
    }

    /** Steals the oldest task FIFO from the top; safe to call concurrently from any thief thread. */
    @SuppressWarnings("unchecked")
    T stealTop() {
        long t = (long) TOP.getAcquire(this);
        VarHandle.fullFence();
        long b = (long) BOTTOM.getAcquire(this);
        if (t >= b) {
            return null;
        }
        Object[] a = this.buffer;
        int idx = (int) (t & (a.length - 1));
        Entry<T> entry = (Entry<T>) ELEM.getAcquire(a, idx);
        if (entry == null) {
            return null;
        }
        if (!TOP.compareAndSet(this, t, t + 1)) {
            return null;
        }
        ELEM.compareAndSet(a, idx, entry, null);
        return entry.task();
    }

    /** Returns true when the deque appears empty (approximate). */
    boolean isEmpty() {
        return (long) TOP.getOpaque(this) >= (long) BOTTOM.getOpaque(this);
    }

    /** Clears remaining references during pool shutdown. */
    int drainTo(java.util.function.Consumer<? super T> consumer) {
        int dropped = 0;
        while (!isEmpty()) {
            T task = stealTop();
            if (task != null) {
                consumer.accept(task);
                dropped++;
            }
        }
        return dropped;
    }

    private Object[] grow(Object[] oldArr, long b, long t) {
        int oldCap = oldArr.length;
        int newCap = oldCap << 1;
        Object[] next = new Object[newCap];
        int oldMask = oldCap - 1;
        int newMask = newCap - 1;
        for (long i = t; i < b; i++) {
            next[(int) (i & newMask)] = ELEM.getAcquire(oldArr, (int) (i & oldMask));
        }
        this.buffer = next;
        return next;
    }
}
