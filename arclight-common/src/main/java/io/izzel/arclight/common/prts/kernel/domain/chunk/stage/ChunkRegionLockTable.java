/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.stage;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Event-driven, deadlock-free multi-chunk write lock table for cross-chunk generation stages
 * (such as FEATURES radius-1 writes) and light cluster solves.
 *
 * <p>Unlike fail-and-retry tryLock schemes that thrash under overlapping cones, a task requesting
 * a sorted set of chunk keys either acquires every key immediately or attaches itself as a FIFO
 * waiter on the first contended key. Releasing a key wakes waiting tasks directly with zero
 * polling, zero spin retries, and zero scheduled timers.
 */
public final class ChunkRegionLockTable {

    /** Active exclusive hold over a sorted, deduplicated set of chunk keys. */
    public static final class Lease implements AutoCloseable {

        private final ChunkRegionLockTable owner;
        private final long[] keys;
        private boolean released;

        private Lease(ChunkRegionLockTable owner, long[] keys) {
            this.owner = owner;
            this.keys = keys;
        }

        /** Number of locked chunk coordinates held by this lease. */
        public int size() {
            return keys.length;
        }

        @Override
        public void close() {
            owner.release(this);
        }
    }

    /** Callback invoked once all requested chunk keys are exclusively held. */
    @FunctionalInterface
    public interface OnAcquired {

        void run(Lease lease);
    }

    private static final class Waiter {
        final long[] keys;
        final OnAcquired callback;
        final boolean urgent;
        boolean cancelled;
        boolean granted;

        Waiter(long[] keys, OnAcquired callback, boolean urgent) {
            this.keys = keys;
            this.callback = callback;
            this.urgent = urgent;
        }
    }

    private static final class Slot {
        boolean held;
        final Deque<Waiter> waiters = new ArrayDeque<>();
    }

    private final Map<Long, Slot> slots = new HashMap<>();
    private long immediateAcquires;
    private long queuedAcquires;
    private long releasedCount;

    /**
     * Requests exclusive locks for the square neighborhood {@code [centerX - radius .. centerX + radius]}
     * by {@code [centerZ - radius .. centerZ + radius]}. Keys are canonicalized in ascending order to
     * prevent circular deadlocks. When {@code urgent} is true, a contended request queues ahead of
     * normal waiters without preempting an already-held lease.
     */
    public void acquireSquare(int centerX, int centerZ, int radius, boolean urgent,
                              OnAcquired callback) {
        if (radius < 0) {
            throw new IllegalArgumentException("radius cannot be negative");
        }
        int side = radius * 2 + 1;
        long[] keys = new long[side * side];
        int n = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                keys[n++] = pack(centerX + dx, centerZ + dz);
            }
        }
        acquireKeys(keys, urgent, callback);
    }

    /** Requests exclusive locks for an arbitrary set of packed chunk keys. */
    public void acquireKeys(long[] rawKeys, boolean urgent, OnAcquired callback) {
        Objects.requireNonNull(rawKeys, "rawKeys");
        Objects.requireNonNull(callback, "callback");
        long[] sorted = canonicalize(rawKeys);
        if (sorted.length == 0) {
            callback.run(new Lease(this, sorted));
            return;
        }
        Lease immediate = null;
        synchronized (this) {
            int blockedIndex = firstHeldIndex(sorted);
            if (blockedIndex < 0) {
                markHeld(sorted);
                immediateAcquires++;
                immediate = new Lease(this, sorted);
            } else {
                Waiter waiter = new Waiter(sorted, callback, urgent);
                enqueue(sorted[blockedIndex], waiter);
                queuedAcquires++;
            }
        }
        if (immediate != null) {
            callback.run(immediate);
        }
    }

    private void release(Lease lease) {
        Deque<Granted> woken = null;
        synchronized (this) {
            if (lease.released) {
                return;
            }
            lease.released = true;
            releasedCount++;
            for (long key : lease.keys) {
                Slot slot = slots.get(key);
                if (slot != null) {
                    slot.held = false;
                }
            }
            // Pass 1 grants urgent waiters across all released keys before normal waiters (Pass 2),
            // so an urgent task blocked on a higher-sorted key still preempts normal tasks on a lower key.
            for (int pass = 0; pass < 2; pass++) {
                boolean urgentOnly = pass == 0;
                for (long key : lease.keys) {
                    Slot slot = slots.get(key);
                    if (slot == null || slot.held) {
                        continue;
                    }
                    while (!slot.waiters.isEmpty()) {
                        Waiter next = slot.waiters.peekFirst();
                        if (next.cancelled || next.granted) {
                            slot.waiters.pollFirst();
                            continue;
                        }
                        if (urgentOnly && !next.urgent) {
                            break;
                        }
                        int blockedIndex = firstHeldIndex(next.keys);
                        if (blockedIndex < 0) {
                            slot.waiters.pollFirst();
                            next.granted = true;
                            markHeld(next.keys);
                            if (woken == null) {
                                woken = new ArrayDeque<>();
                            }
                            woken.addLast(new Granted(next.callback, new Lease(this, next.keys)));
                            break;
                        }
                        if (next.keys[blockedIndex] == key) {
                            break;
                        }
                        slot.waiters.pollFirst();
                        enqueue(next.keys[blockedIndex], next);
                    }
                }
            }
            for (long key : lease.keys) {
                Slot slot = slots.get(key);
                if (slot != null && !slot.held && slot.waiters.isEmpty()) {
                    slots.remove(key);
                }
            }
        }
        if (woken != null) {
            Throwable firstFailure = null;
            for (Granted granted : woken) {
                try {
                    granted.callback.run(granted.lease);
                } catch (Throwable thrown) {
                    granted.lease.close();
                    if (firstFailure == null) {
                        firstFailure = thrown;
                    } else {
                        firstFailure.addSuppressed(thrown);
                    }
                }
            }
            if (firstFailure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (firstFailure instanceof Error error) {
                throw error;
            }
        }
    }

    private record Granted(OnAcquired callback, Lease lease) {
    }

    private int firstHeldIndex(long[] sortedKeys) {
        for (int i = 0; i < sortedKeys.length; i++) {
            Slot slot = slots.get(sortedKeys[i]);
            if (slot != null && slot.held) {
                return i;
            }
        }
        return -1;
    }

    private void markHeld(long[] sortedKeys) {
        for (long key : sortedKeys) {
            slots.computeIfAbsent(key, ignored -> new Slot()).held = true;
        }
    }

    private void enqueue(long blockedKey, Waiter waiter) {
        Slot slot = slots.computeIfAbsent(blockedKey, ignored -> new Slot());
        if (waiter.urgent) {
            slot.waiters.addFirst(waiter);
        } else {
            slot.waiters.addLast(waiter);
        }
    }

    private static long[] canonicalize(long[] raw) {
        if (raw.length == 0) {
            return raw;
        }
        long[] copy = raw.clone();
        Arrays.sort(copy);
        int unique = 1;
        for (int i = 1; i < copy.length; i++) {
            if (copy[i] != copy[unique - 1]) {
                copy[unique++] = copy[i];
            }
        }
        return unique == copy.length ? copy : Arrays.copyOf(copy, unique);
    }

    /** Packs chunk coordinates identically to Minecraft's {@code ChunkPos.asLong(x, z)}. */
    public static long pack(int chunkX, int chunkZ) {
        return (chunkX & 0xFFFFFFFFL) | ((chunkZ & 0xFFFFFFFFL) << 32);
    }

    public synchronized long immediateAcquires() {
        return immediateAcquires;
    }

    public synchronized long queuedAcquires() {
        return queuedAcquires;
    }

    public synchronized long releasedCount() {
        return releasedCount;
    }

    public synchronized int activeSlots() {
        return slots.size();
    }
}
