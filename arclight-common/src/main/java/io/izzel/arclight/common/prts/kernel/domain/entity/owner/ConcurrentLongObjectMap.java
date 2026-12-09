/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Lock-free primitive long-keyed concurrent map backed by 64 open-addressing shards using
 * release-store in-place inserts and copy-on-resize/remove, eliminating Long autoboxing and
 * per-insert array copying on hot world caches. */
public final class ConcurrentLongObjectMap<V> {

    private static final int SHARD_BITS = 6;
    private static final int SHARD_COUNT = 1 << SHARD_BITS;
    private static final int SHARD_SHIFT = 64 - SHARD_BITS;
    private static final long FIB_MIX = 0x9E3779B97F4A7C15L;
    private static final VarHandle KEYS_VH = MethodHandles.arrayElementVarHandle(long[].class);
    private static final VarHandle VALS_VH = MethodHandles.arrayElementVarHandle(Object[].class);

    private static final class Table {
        static final Table EMPTY = new Table(new long[0], new Object[0], 0, 0, false, null);

        final long[] keys;
        final Object[] vals;
        final int mask;
        int size;
        volatile boolean hasZero;
        volatile Object zeroVal;

        Table(long[] keys, Object[] vals, int mask, int size, boolean hasZero, Object zeroVal) {
            this.keys = keys;
            this.vals = vals;
            this.mask = mask;
            this.size = size;
            this.hasZero = hasZero;
            this.zeroVal = zeroVal;
        }
    }

    private static final class Shard {
        final Object lock = new Object();
        volatile Table table;

        Shard(int initialCap) {
            this.table = initialCap > 0
                ? new Table(new long[initialCap], new Object[initialCap], initialCap - 1, 0, false, null)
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
                    t = new Table(new long[0], new Object[0], 0, 0, true, value);
                    shard.table = t;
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
                        int nextSize = t.size + 1;
                        if (nextSize * 10 < keys.length * 6) {
                            VALS_VH.setRelease(t.vals, slot, value);
                            KEYS_VH.setRelease(keys, slot, key);
                            t.size = nextSize;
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
                    shard.table = new Table(new long[0], new Object[0], 0, 0, true, created);
                } else {
                    t.zeroVal = created;
                    t.hasZero = true;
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
            if (emptySlot >= 0 && (t.size + 1) * 10 < t.keys.length * 6) {
                VALS_VH.setRelease(t.vals, emptySlot, created);
                KEYS_VH.setRelease(t.keys, emptySlot, key);
                t.size++;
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
            shard.table = removeAt(t, found);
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
            shard.table = removeAt(t, found);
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

    private static Table resizeAndInsert(Table t, long key, Object value) {
        int nextSize = t.size + 1;
        int cap = t.keys.length == 0 ? 16 : t.keys.length;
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
            if (k != 0L) {
                putEntry(nk, nv, mask, k, VALS_VH.getAcquire(ov, i));
            }
        }
        putEntry(nk, nv, mask, key, value);
        return new Table(nk, nv, mask, nextSize, t.hasZero, t.zeroVal);
    }

    private static Table removeAt(Table t, int skipSlot) {
        int nextSize = t.size - 1;
        if (nextSize <= 0) {
            return t.hasZero
                ? new Table(new long[0], new Object[0], 0, 0, true, t.zeroVal)
                : Table.EMPTY;
        }
        int cap = t.keys.length;
        if (cap > 16 && nextSize * 4 < cap) {
            cap >>>= 1;
        }
        int mask = cap - 1;
        long[] nk = new long[cap];
        Object[] nv = new Object[cap];
        long[] ok = t.keys;
        Object[] ov = t.vals;
        for (int i = 0; i < ok.length; i++) {
            if (i == skipSlot) {
                continue;
            }
            long k = ok[i];
            if (k != 0L) {
                putEntry(nk, nv, mask, k, VALS_VH.getAcquire(ov, i));
            }
        }
        return new Table(nk, nv, mask, nextSize, t.hasZero, t.zeroVal);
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
