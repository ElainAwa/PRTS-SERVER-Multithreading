/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Lock-free primitive long-keyed concurrent map backed by 64 open-addressing shards using
 * release-store in-place inserts and O(1) tombstone deletes with amortized compaction, eliminating
 * Long autoboxing and per-remove array copying on hot world and light caches. */
public final class ConcurrentLongObjectMap<V> {

    private static final int SHARD_BITS = 6;
    private static final int SHARD_COUNT = 1 << SHARD_BITS;
    private static final int SHARD_SHIFT = 64 - SHARD_BITS;
    private static final long FIB_MIX = 0x9E3779B97F4A7C15L;
    private static final long TOMBSTONE = Long.MIN_VALUE;
    private static final VarHandle KEYS_VH = MethodHandles.arrayElementVarHandle(long[].class);
    private static final VarHandle VALS_VH = MethodHandles.arrayElementVarHandle(Object[].class);

    private static final class Table {
        static final Table EMPTY = new Table(new long[0], new Object[0], 0, 0, 0, false, null, false, null);

        final long[] keys;
        final Object[] vals;
        final int mask;
        int size;
        int used;
        volatile boolean hasZero;
        volatile Object zeroVal;
        volatile boolean hasMinLong;
        volatile Object minLongVal;

        Table(long[] keys, Object[] vals, int mask, int size, int used,
              boolean hasZero, Object zeroVal, boolean hasMinLong, Object minLongVal) {
            this.keys = keys;
            this.vals = vals;
            this.mask = mask;
            this.size = size;
            this.used = used;
            this.hasZero = hasZero;
            this.zeroVal = zeroVal;
            this.hasMinLong = hasMinLong;
            this.minLongVal = minLongVal;
        }
    }

    private static final class Shard {
        final Object lock = new Object();
        volatile Table table;

        Shard(int initialCap) {
            this.table = initialCap > 0
                ? new Table(new long[initialCap], new Object[initialCap], initialCap - 1, 0, 0,
                    false, null, false, null)
                : Table.EMPTY;
        }
    }

    private final Shard[] shards = new Shard[SHARD_COUNT];
    private final AtomicInteger totalSize = new AtomicInteger();

    public ConcurrentLongObjectMap() {
        this(0);
    }

    public ConcurrentLongObjectMap(int expectedEntries) {
        int perShard = 0;
        if (expectedEntries > 0) {
            int raw = Math.max(16, ((expectedEntries / SHARD_COUNT) * 2));
            perShard = Integer.highestOneBit(raw - 1) << 1;
        }
        for (int i = 0; i < SHARD_COUNT; i++) {
            shards[i] = new Shard(perShard);
        }
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    @SuppressWarnings("unchecked")
    public V get(long key) {
        if (key == 0L) {
            Table t0 = shards[0].table;
            return t0.hasZero ? (V) t0.zeroVal : null;
        }
        if (key == TOMBSTONE) {
            Table t0 = shards[0].table;
            return t0.hasMinLong ? (V) t0.minLongVal : null;
        }
        long h = mix64(key);
        Table t = shards[(int) (h >>> SHARD_SHIFT)].table;
        int mask = t.mask;
        if (mask == 0) {
            return null;
        }
        long[] keys = t.keys;
        int slot = ((int) h) & mask;
        while (true) {
            long k = (long) KEYS_VH.getAcquire(keys, slot);
            if (k == key) {
                return (V) VALS_VH.getAcquire(t.vals, slot);
            }
            if (k == 0L) {
                return null;
            }
            slot = (slot + 1) & mask;
        }
    }

    @SuppressWarnings("unchecked")
    public V put(long key, V value) {
        if (value == null) {
            return remove(key);
        }
        if (key == 0L) {
            Shard shard = shards[0];
            synchronized (shard.lock) {
                Table t = shard.table;
                if (t == Table.EMPTY) {
                    shard.table = new Table(new long[0], new Object[0], 0, 0, 0, true, value, false, null);
                    totalSize.incrementAndGet();
                    return null;
                }
                Object prev = t.hasZero ? t.zeroVal : null;
                t.zeroVal = value;
                if (!t.hasZero) {
                    t.hasZero = true;
                    totalSize.incrementAndGet();
                }
                return (V) prev;
            }
        }
        if (key == TOMBSTONE) {
            Shard shard = shards[0];
            synchronized (shard.lock) {
                Table t = shard.table;
                if (t == Table.EMPTY) {
                    shard.table = new Table(new long[0], new Object[0], 0, 0, 0, false, null, true, value);
                    totalSize.incrementAndGet();
                    return null;
                }
                Object prev = t.hasMinLong ? t.minLongVal : null;
                t.minLongVal = value;
                if (!t.hasMinLong) {
                    t.hasMinLong = true;
                    totalSize.incrementAndGet();
                }
                return (V) prev;
            }
        }
        long h = mix64(key);
        Shard shard = shards[(int) (h >>> SHARD_SHIFT)];
        synchronized (shard.lock) {
            Table t = shard.table;
            if (t.mask != 0) {
                int slot = ((int) h) & t.mask;
                long[] keys = t.keys;
                while (true) {
                    long k = keys[slot];
                    if (k == key) {
                        Object prev = VALS_VH.getAcquire(t.vals, slot);
                        VALS_VH.setRelease(t.vals, slot, value);
                        return (V) prev;
                    }
                    if (k == 0L) {
                        int nextUsed = t.used + 1;
                        if (nextUsed * 10 < keys.length * 7) {
                            VALS_VH.setRelease(t.vals, slot, value);
                            KEYS_VH.setRelease(keys, slot, key);
                            t.size++;
                            t.used = nextUsed;
                            totalSize.incrementAndGet();
                            return null;
                        }
                        break;
                    }
                    slot = (slot + 1) & t.mask;
                }
            }
            shard.table = resizeAndInsert(t, key, value);
            totalSize.incrementAndGet();
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public V computeIfAbsent(long key, Supplier<V> factory) {
        V existing = get(key);
        if (existing != null) {
            return existing;
        }
        if (key == 0L) {
            Shard shard = shards[0];
            synchronized (shard.lock) {
                Table t = shard.table;
                if (t.hasZero) {
                    return (V) t.zeroVal;
                }
                V created = factory.get();
                if (created == null) {
                    return null;
                }
                if (t == Table.EMPTY) {
                    shard.table = new Table(new long[0], new Object[0], 0, 0, 0, true, created, false, null);
                } else {
                    t.zeroVal = created;
                    t.hasZero = true;
                }
                totalSize.incrementAndGet();
                return created;
            }
        }
        if (key == TOMBSTONE) {
            Shard shard = shards[0];
            synchronized (shard.lock) {
                Table t = shard.table;
                if (t.hasMinLong) {
                    return (V) t.minLongVal;
                }
                V created = factory.get();
                if (created == null) {
                    return null;
                }
                if (t == Table.EMPTY) {
                    shard.table = new Table(new long[0], new Object[0], 0, 0, 0, false, null, true, created);
                } else {
                    t.minLongVal = created;
                    t.hasMinLong = true;
                }
                totalSize.incrementAndGet();
                return created;
            }
        }
        long h = mix64(key);
        Shard shard = shards[(int) (h >>> SHARD_SHIFT)];
        synchronized (shard.lock) {
            Table t = shard.table;
            int emptySlot = -1;
            if (t.mask != 0) {
                int slot = ((int) h) & t.mask;
                long[] keys = t.keys;
                while (true) {
                    long k = keys[slot];
                    if (k == key) {
                        return (V) VALS_VH.getAcquire(t.vals, slot);
                    }
                    if (k == 0L) {
                        emptySlot = slot;
                        break;
                    }
                    slot = (slot + 1) & t.mask;
                }
            }
            V created = factory.get();
            if (created == null) {
                return null;
            }
            if (emptySlot >= 0 && (t.used + 1) * 10 < t.keys.length * 7) {
                VALS_VH.setRelease(t.vals, emptySlot, created);
                KEYS_VH.setRelease(t.keys, emptySlot, key);
                t.size++;
                t.used++;
            } else {
                shard.table = resizeAndInsert(t, key, created);
            }
            totalSize.incrementAndGet();
            return created;
        }
    }

    @SuppressWarnings("unchecked")
    public V remove(long key) {
        if (key == 0L) {
            Shard shard = shards[0];
            synchronized (shard.lock) {
                Table t = shard.table;
                if (!t.hasZero) {
                    return null;
                }
                Object prev = t.zeroVal;
                t.hasZero = false;
                t.zeroVal = null;
                totalSize.decrementAndGet();
                return (V) prev;
            }
        }
        if (key == TOMBSTONE) {
            Shard shard = shards[0];
            synchronized (shard.lock) {
                Table t = shard.table;
                if (!t.hasMinLong) {
                    return null;
                }
                Object prev = t.minLongVal;
                t.hasMinLong = false;
                t.minLongVal = null;
                totalSize.decrementAndGet();
                return (V) prev;
            }
        }
        long h = mix64(key);
        Shard shard = shards[(int) (h >>> SHARD_SHIFT)];
        synchronized (shard.lock) {
            Table t = shard.table;
            if (t.mask == 0) {
                return null;
            }
            int found = findSlot(t, key, h);
            if (found < 0) {
                return null;
            }
            Object prev = VALS_VH.getAcquire(t.vals, found);
            tombstoneAt(shard, t, found);
            totalSize.decrementAndGet();
            return (V) prev;
        }
    }

    public boolean remove(long key, V expected) {
        if (expected == null) {
            return false;
        }
        if (key == 0L) {
            Shard shard = shards[0];
            synchronized (shard.lock) {
                Table t = shard.table;
                if (!t.hasZero || !Objects.equals(t.zeroVal, expected)) {
                    return false;
                }
                t.hasZero = false;
                t.zeroVal = null;
                totalSize.decrementAndGet();
                return true;
            }
        }
        if (key == TOMBSTONE) {
            Shard shard = shards[0];
            synchronized (shard.lock) {
                Table t = shard.table;
                if (!t.hasMinLong || !Objects.equals(t.minLongVal, expected)) {
                    return false;
                }
                t.hasMinLong = false;
                t.minLongVal = null;
                totalSize.decrementAndGet();
                return true;
            }
        }
        long h = mix64(key);
        Shard shard = shards[(int) (h >>> SHARD_SHIFT)];
        synchronized (shard.lock) {
            Table t = shard.table;
            if (t.mask == 0) {
                return false;
            }
            int found = findSlot(t, key, h);
            if (found < 0 || !Objects.equals(VALS_VH.getAcquire(t.vals, found), expected)) {
                return false;
            }
            tombstoneAt(shard, t, found);
            totalSize.decrementAndGet();
            return true;
        }
    }

    public int size() {
        return totalSize.get();
    }

    private static int findSlot(Table t, long key, long h) {
        int mask = t.mask;
        long[] keys = t.keys;
        int slot = ((int) h) & mask;
        while (true) {
            long k = keys[slot];
            if (k == key) {
                return slot;
            }
            if (k == 0L) {
                return -1;
            }
            slot = (slot + 1) & mask;
        }
    }

    private static void tombstoneAt(Shard shard, Table t, int slot) {
        VALS_VH.setRelease(t.vals, slot, null);
        KEYS_VH.setRelease(t.keys, slot, TOMBSTONE);
        int nextSize = t.size - 1;
        t.size = nextSize;
        if (nextSize <= 0) {
            if (!t.hasZero && !t.hasMinLong) {
                shard.table = Table.EMPTY;
            } else if (t.keys.length > 32) {
                shard.table = new Table(new long[0], new Object[0], 0, 0, 0,
                    t.hasZero, t.zeroVal, t.hasMinLong, t.minLongVal);
            }
            return;
        }
        // Amortized compaction/shrink: only rebuilds after >= cap/2 tombstones accumulate on a sparse shard.
        int cap = t.keys.length;
        if (cap > 32 && nextSize * 8 < cap && (t.used - nextSize) * 2 >= cap) {
            shard.table = compactTable(t);
        }
    }

    private static Table resizeAndInsert(Table t, long key, Object value) {
        int nextSize = t.size + 1;
        int cap = 16;
        while (nextSize * 10 >= cap * 6) {
            cap <<= 1;
        }
        int mask = cap - 1;
        long[] nk = new long[cap];
        Object[] nv = new Object[cap];
        long[] ok = t.keys;
        Object[] ov = t.vals;
        for (int i = 0; i < ok.length; i++) {
            long k = ok[i];
            if (k != 0L && k != TOMBSTONE) {
                putEntry(nk, nv, mask, k, VALS_VH.getAcquire(ov, i));
            }
        }
        putEntry(nk, nv, mask, key, value);
        return new Table(nk, nv, mask, nextSize, nextSize, t.hasZero, t.zeroVal, t.hasMinLong, t.minLongVal);
    }

    private static Table compactTable(Table t) {
        int live = t.size;
        int cap = 16;
        while (live * 10 >= cap * 6) {
            cap <<= 1;
        }
        int mask = cap - 1;
        long[] nk = new long[cap];
        Object[] nv = new Object[cap];
        long[] ok = t.keys;
        Object[] ov = t.vals;
        for (int i = 0; i < ok.length; i++) {
            long k = ok[i];
            if (k != 0L && k != TOMBSTONE) {
                putEntry(nk, nv, mask, k, VALS_VH.getAcquire(ov, i));
            }
        }
        return new Table(nk, nv, mask, live, live, t.hasZero, t.zeroVal, t.hasMinLong, t.minLongVal);
    }

    private static void putEntry(long[] keys, Object[] vals, int mask, long key, Object val) {
        int slot = ((int) mix64(key)) & mask;
        while (keys[slot] != 0L) {
            slot = (slot + 1) & mask;
        }
        keys[slot] = key;
        vals[slot] = val;
    }

    /** Immutable per-chunk section bucket bundling sorted keys, pre-decoded section Ys, and sections. */
    public record SectionBucket<T>(long[] ids, int[] ys, T[] sections) {
    }

    /** Bijective Fibonacci mix for callers that want raw coordinate mixing. */
    public static long mixRaw(long raw) {
        return raw * FIB_MIX;
    }
}
