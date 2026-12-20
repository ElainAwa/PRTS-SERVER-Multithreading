/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;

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

    private static final GenericCancel NO_CANCEL = new GenericCancel() {
        @Override
        public boolean cancelled() {
            return false;
        }

        @Override
        public boolean cancel() {
            return false;
        }
    };

    private static final class PendingItem {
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
            return dispatchAcquired(item, false);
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
            return dispatchAcquired(item, false);
        }
        return true;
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

    private static boolean dispatchAcquired(PendingItem item, boolean inlineOnReject) {
        WorkerPool.GenericHandle handle = item.pool.submitGeneric(ignored -> {
            try {
                item.body.run();
            } finally {
                releaseAndDrain(item.sortedKeys);
                if (item.onComplete != null) {
                    item.onComplete.run();
                }
            }
        }, NO_CANCEL);
        if (handle != null) {
            return true;
        }
        if (inlineOnReject) {
            try {
                item.body.run();
            } finally {
                releaseAndDrain(item.sortedKeys);
                if (item.onComplete != null) {
                    item.onComplete.run();
                }
            }
            return true;
        }
        releaseAndDrain(item.sortedKeys);
        return false;
    }

    private static void releaseAndDrain(String[] sortedKeys) {
        if (sortedKeys == null || sortedKeys.length == 0) {
            return;
        }
        List<PendingItem> ready = null;
        synchronized (COORD_LOCK) {
            markBusyLocked(sortedKeys, false);
            for (int i = 0; i < sortedKeys.length; i++) {
                LaneSlot s = SLOTS.get(sortedKeys[i]);
                if (s == null) {
                    continue;
                }
                while (!s.busy && !s.waiters.isEmpty()) {
                    PendingItem next = s.waiters.pollFirst();
                    LaneSlot blocker = findFirstBusySlotLocked(next.sortedKeys);
                    if (blocker == null) {
                        markBusyLocked(next.sortedKeys, true);
                        if (ready == null) {
                            ready = new ArrayList<>(4);
                        }
                        ready.add(next);
                        break;
                    }
                    blocker.waiters.addLast(next);
                }
            }
        }
        if (ready != null) {
            for (int i = 0, n = ready.size(); i < n; i++) {
                dispatchAcquired(ready.get(i), true);
            }
        }
    }

    private static LaneSlot findFirstBusySlotLocked(String[] sortedKeys) {
        for (int i = 0; i < sortedKeys.length; i++) {
            LaneSlot s = slotLocked(sortedKeys[i]);
            if (s.busy) {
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
