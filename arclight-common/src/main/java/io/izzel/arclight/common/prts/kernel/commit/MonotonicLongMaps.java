/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/** Direct-indexed power-of-two ring maps for monotonic ticket and slot identifiers with hash-map
 * spillover on collision, eliminating open-addressing probes and shiftKeys on steady-state churn. */
final class MonotonicLongMaps {

    private static final long EMPTY = Long.MIN_VALUE;
    private static final int INITIAL_CAP = 64;
    private static final int MAX_CAP = 32768;

    private MonotonicLongMaps() {
    }

    static final class ObjMap<V> {
        private long[] keys;
        private Object[] vals;
        private int mask;
        private int ringSize;
        private Long2ObjectOpenHashMap<V> overflow;

        ObjMap() {
            this.keys = new long[INITIAL_CAP];
            Arrays.fill(this.keys, EMPTY);
            this.vals = new Object[INITIAL_CAP];
            this.mask = INITIAL_CAP - 1;
        }

        @SuppressWarnings("unchecked")
        V get(long key) {
            if (key != EMPTY) {
                int slot = (int) key & mask;
                if (keys[slot] == key) {
                    return (V) vals[slot];
                }
            }
            return overflow == null || overflow.isEmpty() ? null : overflow.get(key);
        }

        boolean containsKey(long key) {
            if (key != EMPTY) {
                int slot = (int) key & mask;
                if (keys[slot] == key) {
                    return true;
                }
            }
            return overflow != null && !overflow.isEmpty() && overflow.containsKey(key);
        }

        @SuppressWarnings("unchecked")
        V put(long key, V value) {
            if (key == EMPTY) {
                return overflowMap().put(key, value);
            }
            int slot = (int) key & mask;
            long existing = keys[slot];
            if (existing == key) {
                V prev = (V) vals[slot];
                vals[slot] = value;
                return prev;
            }
            if (existing != EMPTY && keys.length < MAX_CAP) {
                grow();
                slot = (int) key & mask;
                existing = keys[slot];
                if (existing == key) {
                    V prev = (V) vals[slot];
                    vals[slot] = value;
                    return prev;
                }
            }
            if (existing == EMPTY) {
                V prev = overflow == null || overflow.isEmpty() ? null : overflow.remove(key);
                keys[slot] = key;
                vals[slot] = value;
                ringSize++;
                if (ringSize > (keys.length >>> 1) && keys.length < MAX_CAP) {
                    grow();
                }
                return prev;
            }
            return overflowMap().put(key, value);
        }

        @SuppressWarnings("unchecked")
        V remove(long key) {
            if (key != EMPTY) {
                int slot = (int) key & mask;
                if (keys[slot] == key) {
                    V prev = (V) vals[slot];
                    keys[slot] = EMPTY;
                    vals[slot] = null;
                    ringSize--;
                    return prev;
                }
            }
            return overflow == null || overflow.isEmpty() ? null : overflow.remove(key);
        }

        void putContiguous(long baseKey, V[] values, int count) {
            if (count <= 0) {
                return;
            }
            while (keys.length < MAX_CAP && (ringSize + count) > (keys.length >>> 1)) {
                grow();
            }
            if ((overflow == null || overflow.isEmpty()) && baseKey != EMPTY
                && baseKey + count - 1L != EMPTY && ringSize + count <= keys.length) {
                long[] ks = keys;
                Object[] vs = vals;
                int m = mask;
                boolean allFree = true;
                for (int i = 0; i < count; i++) {
                    if (ks[(int) (baseKey + i) & m] != EMPTY) {
                        allFree = false;
                        break;
                    }
                }
                if (allFree) {
                    for (int i = 0; i < count; i++) {
                        long k = baseKey + i;
                        int slot = (int) k & m;
                        ks[slot] = k;
                        vs[slot] = values[i];
                    }
                    ringSize += count;
                    return;
                }
            }
            for (int i = 0; i < count; i++) {
                put(baseKey + i, values[i]);
            }
        }

        void removeContiguous(long baseKey, int count) {
            if (count <= 0) {
                return;
            }
            if ((overflow == null || overflow.isEmpty()) && baseKey != EMPTY) {
                long[] ks = keys;
                Object[] vs = vals;
                int m = mask;
                int removed = 0;
                for (int i = 0; i < count; i++) {
                    long k = baseKey + i;
                    int slot = (int) k & m;
                    if (ks[slot] == k) {
                        ks[slot] = EMPTY;
                        vs[slot] = null;
                        removed++;
                    }
                }
                ringSize -= removed;
                return;
            }
            for (int i = 0; i < count; i++) {
                remove(baseKey + i);
            }
        }

        int size() {
            return ringSize + (overflow == null ? 0 : overflow.size());
        }

        boolean isEmpty() {
            return size() == 0;
        }

        void clear() {
            if (ringSize > 0) {
                Arrays.fill(keys, EMPTY);
                Arrays.fill(vals, null);
                ringSize = 0;
            }
            if (overflow != null && !overflow.isEmpty()) {
                overflow.clear();
            }
        }

        @SuppressWarnings("unchecked")
        Collection<V> values() {
            int total = size();
            if (total == 0) {
                return List.of();
            }
            List<V> result = new ArrayList<>(total);
            if (ringSize > 0) {
                for (int i = 0; i < keys.length; i++) {
                    if (keys[i] != EMPTY) {
                        result.add((V) vals[i]);
                    }
                }
            }
            if (overflow != null && !overflow.isEmpty()) {
                result.addAll(overflow.values());
            }
            return result;
        }

        List<Long> keyList() {
            int total = size();
            if (total == 0) {
                return List.of();
            }
            List<Long> result = new ArrayList<>(total);
            if (ringSize > 0) {
                for (long k : keys) {
                    if (k != EMPTY) {
                        result.add(k);
                    }
                }
            }
            if (overflow != null && !overflow.isEmpty()) {
                result.addAll(overflow.keySet());
            }
            return result;
        }

        private Long2ObjectOpenHashMap<V> overflowMap() {
            if (overflow == null) {
                overflow = new Long2ObjectOpenHashMap<>(64);
            }
            return overflow;
        }

        private void grow() {
            int newCap = Math.min(MAX_CAP, keys.length << 1);
            long[] oldKeys = keys;
            Object[] oldVals = vals;
            keys = new long[newCap];
            Arrays.fill(keys, EMPTY);
            vals = new Object[newCap];
            mask = newCap - 1;
            ringSize = 0;
            for (int i = 0; i < oldKeys.length; i++) {
                long k = oldKeys[i];
                if (k != EMPTY) {
                    int s = (int) k & mask;
                    if (keys[s] == EMPTY) {
                        keys[s] = k;
                        vals[s] = oldVals[i];
                        ringSize++;
                    } else {
                        @SuppressWarnings("unchecked")
                        V v = (V) oldVals[i];
                        overflowMap().put(k, v);
                    }
                }
            }
        }
    }

    static final class LongMap {
        private final long defaultValue;
        private long[] keys;
        private long[] vals;
        private int mask;
        private int ringSize;
        private Long2LongOpenHashMap overflow;

        LongMap(long defaultValue) {
            this.defaultValue = defaultValue;
            this.keys = new long[INITIAL_CAP];
            Arrays.fill(this.keys, EMPTY);
            this.vals = new long[INITIAL_CAP];
            this.mask = INITIAL_CAP - 1;
        }

        long get(long key) {
            if (key != EMPTY) {
                int slot = (int) key & mask;
                if (keys[slot] == key) {
                    return vals[slot];
                }
            }
            return overflow == null || overflow.isEmpty() ? defaultValue : overflow.get(key);
        }

        long addTo(long key, long delta) {
            long current = get(key);
            long updated = current + delta;
            put(key, updated);
            return current;
        }

        long sumValues() {
            long sum = 0L;
            if (ringSize > 0) {
                for (int i = 0; i < keys.length; i++) {
                    if (keys[i] != EMPTY) {
                        sum += vals[i];
                    }
                }
            }
            if (overflow != null && !overflow.isEmpty()) {
                for (long v : overflow.values()) {
                    sum += v;
                }
            }
            return sum;
        }

        boolean isEmpty() {
            return ringSize == 0 && (overflow == null || overflow.isEmpty());
        }

        long put(long key, long value) {
            if (key == EMPTY) {
                return overflowMap().put(key, value);
            }
            int slot = (int) key & mask;
            long existing = keys[slot];
            if (existing == key) {
                long prev = vals[slot];
                vals[slot] = value;
                return prev;
            }
            if (existing != EMPTY && keys.length < MAX_CAP) {
                grow();
                slot = (int) key & mask;
                existing = keys[slot];
                if (existing == key) {
                    long prev = vals[slot];
                    vals[slot] = value;
                    return prev;
                }
            }
            if (existing == EMPTY) {
                long prev = overflow == null || overflow.isEmpty() ? defaultValue : overflow.remove(key);
                keys[slot] = key;
                vals[slot] = value;
                ringSize++;
                if (ringSize > (keys.length >>> 1) && keys.length < MAX_CAP) {
                    grow();
                }
                return prev;
            }
            return overflowMap().put(key, value);
        }

        long remove(long key) {
            if (key != EMPTY) {
                int slot = (int) key & mask;
                if (keys[slot] == key) {
                    long prev = vals[slot];
                    keys[slot] = EMPTY;
                    ringSize--;
                    return prev;
                }
            }
            return overflow == null ? defaultValue : overflow.remove(key);
        }

        void putContiguous(long baseKey, long[] values, int count) {
            if (count <= 0) {
                return;
            }
            while (keys.length < MAX_CAP && (ringSize + count) > (keys.length >>> 1)) {
                grow();
            }
            if ((overflow == null || overflow.isEmpty()) && baseKey != EMPTY
                && baseKey + count - 1L != EMPTY && ringSize + count <= keys.length) {
                long[] ks = keys;
                long[] vs = vals;
                int m = mask;
                boolean allFree = true;
                for (int i = 0; i < count; i++) {
                    if (ks[(int) (baseKey + i) & m] != EMPTY) {
                        allFree = false;
                        break;
                    }
                }
                if (allFree) {
                    for (int i = 0; i < count; i++) {
                        long k = baseKey + i;
                        int slot = (int) k & m;
                        ks[slot] = k;
                        vs[slot] = values[i];
                    }
                    ringSize += count;
                    return;
                }
            }
            for (int i = 0; i < count; i++) {
                put(baseKey + i, values[i]);
            }
        }

        void removeContiguous(long baseKey, int count) {
            if (count <= 0) {
                return;
            }
            if ((overflow == null || overflow.isEmpty()) && baseKey != EMPTY) {
                long[] ks = keys;
                int m = mask;
                int removed = 0;
                for (int i = 0; i < count; i++) {
                    long k = baseKey + i;
                    int slot = (int) k & m;
                    if (ks[slot] == k) {
                        ks[slot] = EMPTY;
                        removed++;
                    }
                }
                ringSize -= removed;
                return;
            }
            for (int i = 0; i < count; i++) {
                remove(baseKey + i);
            }
        }

        int size() {
            return ringSize + (overflow == null ? 0 : overflow.size());
        }

        void clear() {
            if (ringSize > 0) {
                Arrays.fill(keys, EMPTY);
                ringSize = 0;
            }
            if (overflow != null && !overflow.isEmpty()) {
                overflow.clear();
            }
        }

        private Long2LongOpenHashMap overflowMap() {
            if (overflow == null) {
                overflow = new Long2LongOpenHashMap(64);
                overflow.defaultReturnValue(defaultValue);
            }
            return overflow;
        }

        private void grow() {
            int newCap = Math.min(MAX_CAP, keys.length << 1);
            long[] oldKeys = keys;
            long[] oldVals = vals;
            keys = new long[newCap];
            Arrays.fill(keys, EMPTY);
            vals = new long[newCap];
            mask = newCap - 1;
            ringSize = 0;
            for (int i = 0; i < oldKeys.length; i++) {
                long k = oldKeys[i];
                if (k != EMPTY) {
                    int s = (int) k & mask;
                    if (keys[s] == EMPTY) {
                        keys[s] = k;
                        vals[s] = oldVals[i];
                        ringSize++;
                    } else {
                        overflowMap().put(k, oldVals[i]);
                    }
                }
            }
        }
    }

    static final class LongSet {
        private long[] keys;
        private int mask;
        private int ringSize;
        private LongOpenHashSet overflow;

        LongSet() {
            this.keys = new long[INITIAL_CAP];
            Arrays.fill(this.keys, EMPTY);
            this.mask = INITIAL_CAP - 1;
        }

        boolean contains(long key) {
            if (key != EMPTY) {
                int slot = (int) key & mask;
                if (keys[slot] == key) {
                    return true;
                }
            }
            return overflow != null && !overflow.isEmpty() && overflow.contains(key);
        }

        boolean add(long key) {
            if (key == EMPTY) {
                return overflowSet().add(key);
            }
            int slot = (int) key & mask;
            long existing = keys[slot];
            if (existing == key) {
                return false;
            }
            if (existing != EMPTY && keys.length < MAX_CAP) {
                grow();
                slot = (int) key & mask;
                existing = keys[slot];
                if (existing == key) {
                    return false;
                }
            }
            if (existing == EMPTY) {
                if (overflow != null && !overflow.isEmpty() && overflow.contains(key)) {
                    return false;
                }
                keys[slot] = key;
                ringSize++;
                if (ringSize > (keys.length >>> 1) && keys.length < MAX_CAP) {
                    grow();
                }
                return true;
            }
            return overflowSet().add(key);
        }

        boolean remove(long key) {
            if (key != EMPTY) {
                int slot = (int) key & mask;
                if (keys[slot] == key) {
                    keys[slot] = EMPTY;
                    ringSize--;
                    return true;
                }
            }
            return overflow != null && !overflow.isEmpty() && overflow.remove(key);
        }

        private LongOpenHashSet overflowSet() {
            if (overflow == null) {
                overflow = new LongOpenHashSet(64);
            }
            return overflow;
        }

        private void grow() {
            int newCap = Math.min(MAX_CAP, keys.length << 1);
            long[] oldKeys = keys;
            keys = new long[newCap];
            Arrays.fill(keys, EMPTY);
            mask = newCap - 1;
            ringSize = 0;
            for (long k : oldKeys) {
                if (k != EMPTY) {
                    int s = (int) k & mask;
                    if (keys[s] == EMPTY) {
                        keys[s] = k;
                        ringSize++;
                    } else {
                        overflowSet().add(k);
                    }
                }
            }
        }
    }
}
