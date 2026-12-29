/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Process-wide non-blocking lane coordinator guaranteeing at most one in-flight execution per
 * L1 mod lane or cross-dimension topology key across all dimensions and tick phases. Waiting work
 * stays queued off worker threads and chains directly on completion without lost wakeups. */
public final class ModLaneCoordinator {

    private static final class PendingItem implements WorkerPool.DropAware {
        final String[] sortedKeys;
        final WorkerPool pool;
        final Runnable body;
        final Runnable onComplete;

        PendingItem(String[] sortedKeys, WorkerPool pool, Runnable body, Runnable onComplete) {
            this.sortedKeys = sortedKeys;
            this.pool = pool;
            this.body = body;
            this.onComplete = onComplete;
        }

        @Override
        public void run() {
            try {
                body.run();
            } finally {
                finish();
            }
        }

        @Override
        public void dropped() {
            try {
                cancelBody();
            } finally {
                finish();
            }
        }

        void cancelBody() {
            if (body instanceof WorkerPool.DropAware aware) {
                aware.dropped();
            }
        }

        private void finish() {
            try {
                releaseAndDrain(sortedKeys);
            } finally {
                if (onComplete != null) {
                    onComplete.run();
                }
            }
        }
    }

    private static final class LaneSlot {
        boolean busy;
        final ArrayDeque<PendingItem> waiters = new ArrayDeque<>(4);
    }

    // Leaf lock guarding only O(K) slot busy/waiter transitions; never held during pool submit or body execution.
    private static final Object COORD_LOCK = new Object();
    private static final Map<String, LaneSlot> SLOTS = new HashMap<>(64);

    private ModLaneCoordinator() {
    }

    /** Submits {@code body} onto {@code pool} once every key in {@code requiredKeys} can be held
     * exclusively process-wide. Keys are acquired atomically and queued on the first busy lane
     * on contention so worker threads never spin, deadlock, or lose wakeups. */
    public static boolean submitExclusive(WorkerPool pool, String[] requiredKeys,
                                          Runnable body, Runnable onComplete) {
        if (pool == null || body == null) {
            return false;
        }
        String[] sorted = normalizeKeys(requiredKeys);
        PendingItem item = new PendingItem(sorted, pool, body, onComplete);
        if (sorted.length == 0) {
            return dispatchAcquired(item);
        }
        boolean acquired;
        synchronized (COORD_LOCK) {
            LaneSlot blocker = findFirstBusySlotLocked(sorted);
            if (blocker == null) {
                markBusyLocked(sorted, true);
                acquired = true;
            } else {
                blocker.waiters.addLast(item);
                acquired = false;
            }
        }
        if (acquired) {
            return dispatchAcquired(item);
        }
        return true;
    }

    /**
     * A rejected DAG node still belongs to its wave. The initial attempt released its keys, so
     * the host must acquire all of them again before running the original gated body. Never hold
     * keys while waiting for the host, or block the host while another wave owns a key.
     */
    public static final class DeferredQueue {
        private record Deferred(String[] keys, Runnable body) {
        }

        // Repeated polling under contention should not allocate a queue node on every spin.
        private ArrayDeque<Deferred> queue;
        private volatile boolean pending;

        public void add(String[] keys, Runnable body) {
            Deferred task = new Deferred(normalizeKeys(keys), body);
            synchronized (COORD_LOCK) {
                if (queue == null) {
                    queue = new ArrayDeque<>(4);
                }
                queue.addLast(task);
                pending = true;
            }
        }

        public boolean isEmpty() {
            return !pending;
        }

        private Deferred poll(boolean acquire) {
            if (!pending) {
                return null;
            }
            synchronized (COORD_LOCK) {
                if (!pending) {
                    return null;
                }
                Deferred task = queue.removeFirst();
                if (acquire && findFirstBusySlotLocked(task.keys) != null) {
                    queue.addLast(task);
                    return null;
                }
                if (acquire) {
                    markBusyLocked(task.keys, true);
                }
                pending = !queue.isEmpty();
                return task;
            }
        }

        public boolean tryRunOne() {
            Deferred task = poll(true);
            if (task == null) {
                return false;
            }
            try {
                task.body.run();
            } finally {
                releaseAndDrain(task.keys);
            }
            return true;
        }

        /** Called only after the owning graph has cancelled unstarted nodes. */
        public boolean discardOne() {
            Deferred task = poll(false);
            if (task == null) {
                return false;
            }
            if (task.body instanceof WorkerPool.DropAware aware) {
                aware.dropped();
            }
            return true;
        }
    }

    /** Attempts immediate process-wide acquisition of a single lane key without blocking. */
    public static boolean tryAcquire(String laneKey) {
        if (laneKey == null || laneKey.isEmpty()) {
            return true;
        }
        synchronized (COORD_LOCK) {
            LaneSlot s = slotLocked(laneKey);
            if (s.busy) {
                return false;
            }
            s.busy = true;
            return true;
        }
    }

    /** Releases a single lane key acquired via {@link #tryAcquire(String)} and wakes queued work. */
    public static void release(String laneKey) {
        if (laneKey == null || laneKey.isEmpty()) {
            return;
        }
        releaseAndDrain(new String[]{laneKey});
    }

    /** Clears all lane slots (intended for tests only when no tasks are in flight). */
    public static void resetForTests() {
        synchronized (COORD_LOCK) {
            SLOTS.clear();
        }
    }

    private static boolean dispatchAcquired(PendingItem item) {
        if (item.pool.submitFast(item)) {
            return true;
        }
        releaseAndDrain(item.sortedKeys);
        return false;
    }

    private static void releaseAndDrain(String[] sortedKeys) {
        if (sortedKeys.length == 0) {
            return;
        }
        ArrayDeque<PendingItem> ready = releaseKeys(sortedKeys, null);
        Throwable failure = null;
        // Already accepted waiters cannot be handed back to their callers. A full pool can
        // reject an entire lane, so use a worklist instead of nesting one call per waiter.
        while (ready != null && !ready.isEmpty()) {
            PendingItem item = ready.removeFirst();
            if (item.pool.submitFast(item)) {
                continue;
            }
            try {
                if (item.pool.accepting()) {
                    item.body.run();
                } else {
                    item.cancelBody();
                }
            } catch (Throwable t) {
                if (failure == null) {
                    failure = t;
                }
            } finally {
                releaseKeys(item.sortedKeys, ready);
            }
            if (item.onComplete != null) {
                try {
                    item.onComplete.run();
                } catch (Throwable t) {
                    if (failure == null) {
                        failure = t;
                    }
                }
            }
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException ex) {
            throw ex;
        }
        if (failure != null) {
            throw new RuntimeException(failure);
        }
    }

    private static ArrayDeque<PendingItem> releaseKeys(String[] keys, ArrayDeque<PendingItem> ready) {
        synchronized (COORD_LOCK) {
            markBusyLocked(keys, false);
            for (String key : keys) {
                LaneSlot slot = SLOTS.get(key);
                while (!slot.busy && !slot.waiters.isEmpty()) {
                    PendingItem next = slot.waiters.removeFirst();
                    LaneSlot blocker = findFirstBusySlotLocked(next.sortedKeys);
                    if (blocker == null) {
                        markBusyLocked(next.sortedKeys, true);
                        if (ready == null) {
                            ready = new ArrayDeque<>(4);
                        }
                        ready.addLast(next);
                    } else {
                        blocker.waiters.addLast(next);
                    }
                }
                if (!slot.busy && slot.waiters.isEmpty()) {
                    SLOTS.remove(key);
                }
            }
        }
        return ready;
    }

    private static LaneSlot findFirstBusySlotLocked(String[] sortedKeys) {
        for (int i = 0; i < sortedKeys.length; i++) {
            LaneSlot s = SLOTS.get(sortedKeys[i]);
            if (s != null && s.busy) {
                return s;
            }
        }
        return null;
    }

    private static void markBusyLocked(String[] sortedKeys, boolean busy) {
        for (int i = 0; i < sortedKeys.length; i++) {
            slotLocked(sortedKeys[i]).busy = busy;
        }
    }

    private static LaneSlot slotLocked(String key) {
        return SLOTS.computeIfAbsent(key, ignored -> new LaneSlot());
    }

    private static String[] normalizeKeys(String[] raw) {
        if (raw == null || raw.length == 0) {
            return new String[0];
        }
        List<String> list = new ArrayList<>(raw.length);
        for (String k : raw) {
            if (k != null && !k.isEmpty()) {
                list.add(k);
            }
        }
        if (list.isEmpty()) {
            return new String[0];
        }
        String[] arr = list.toArray(new String[0]);
        Arrays.sort(arr);
        int unique = 1;
        for (int i = 1; i < arr.length; i++) {
            if (!arr[i].equals(arr[unique - 1])) {
                arr[unique++] = arr[i];
            }
        }
        return unique == arr.length ? arr : Arrays.copyOf(arr, unique);
    }
}
