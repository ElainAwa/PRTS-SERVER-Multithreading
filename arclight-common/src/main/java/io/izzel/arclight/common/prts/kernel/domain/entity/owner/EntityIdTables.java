/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.Arrays;

/** Primitive int-keyed hash tables avoiding boxed Integer allocations on entity owner hot paths. */
final class EntityIdTables {

    private EntityIdTables() {
    }

    static final class FastEntityIdSet {
        private static final int BIT_LIMIT = 262144;
        private long[] words;
        private IntOpenHashSet overflow;

        FastEntityIdSet(int expected) {
            int initWords = Math.min(BIT_LIMIT >>> 6, Math.max(16, (expected + 63) >>> 6));
            this.words = new long[initWords];
        }

        boolean add(int id) {
            if (id >= 0 && id < BIT_LIMIT) {
                int w = id >>> 6;
                if (w >= words.length) {
                    int next = Math.min(BIT_LIMIT >>> 6, Math.max(w + 1, words.length << 1));
                    words = java.util.Arrays.copyOf(words, next);
                }
                long bit = 1L << id;
                long prev = words[w];
                if ((prev & bit) != 0L) {
                    return false;
                }
                words[w] = prev | bit;
                return true;
            }
            if (overflow == null) {
                overflow = new IntOpenHashSet(16);
            }
            return overflow.add(id);
        }

        boolean contains(int id) {
            if (id >= 0 && id < BIT_LIMIT) {
                int w = id >>> 6;
                return w < words.length && (words[w] & (1L << id)) != 0L;
            }
            return overflow != null && overflow.contains(id);
        }

        void clear() {
            java.util.Arrays.fill(words, 0L);
            if (overflow != null && !overflow.isEmpty()) {
                overflow.clear();
            }
        }
    }

    @FunctionalInterface
    interface IntObjectConsumer<V> {
        void accept(int key, V value);
    }

    /** Dense array-backed entity-id map with Int2ObjectOpenHashMap spillover for negative or huge ids. */
    static final class FastEntityIdMap<V> {
        private static final int ARRAY_LIMIT = 262144;
        private static final Object REMOVED = new Object();
        private Object[] dense;
        private int[] activeIds;
        private int activeCount;
        private Int2ObjectOpenHashMap<V> overflow;
        private int size;

        FastEntityIdMap(int expected) {
            int init = Math.min(ARRAY_LIMIT, Math.max(64, Integer.highestOneBit(Math.max(16, expected - 1)) << 1));
            this.dense = new Object[init];
            this.activeIds = new int[Math.max(64, Math.min(4096, expected))];
        }

        @SuppressWarnings("unchecked")
        V get(int id) {
            if (id >= 0 && id < ARRAY_LIMIT) {
                if (id >= dense.length) {
                    return null;
                }
                Object v = dense[id];
                return v == REMOVED ? null : (V) v;
            }
            return overflow == null ? null : overflow.get(id);
        }

        @SuppressWarnings("unchecked")
        V put(int id, V value) {
            if (id >= 0 && id < ARRAY_LIMIT) {
                if (id >= dense.length) {
                    int next = Math.min(ARRAY_LIMIT, Math.max(id + 1, dense.length << 1));
                    dense = java.util.Arrays.copyOf(dense, next);
                    if (next > ServerThreadOwnerPhase.highWaterEntityId) {
                        ServerThreadOwnerPhase.highWaterEntityId = next;
                    }
                }
                Object rawPrev = dense[id];
                V prev = rawPrev == REMOVED ? null : (V) rawPrev;
                if (rawPrev == null && value != null) {
                    if (activeCount == activeIds.length) {
                        activeIds = java.util.Arrays.copyOf(activeIds, activeIds.length << 1);
                    }
                    activeIds[activeCount++] = id;
                }
                dense[id] = value == null ? (rawPrev == null ? null : REMOVED) : value;
                if (prev == null && value != null) {
                    size++;
                } else if (prev != null && value == null) {
                    size--;
                }
                return prev;
            }
            if (overflow == null) {
                overflow = new Int2ObjectOpenHashMap<>(16);
            }
            V prev = overflow.put(id, value);
            if (prev == null && value != null) {
                size++;
            } else if (prev != null && value == null) {
                size--;
            }
            return prev;
        }

        @SuppressWarnings("unchecked")
        V remove(int id) {
            if (id >= 0 && id < ARRAY_LIMIT) {
                if (id >= dense.length) {
                    return null;
                }
                Object rawPrev = dense[id];
                if (rawPrev != null && rawPrev != REMOVED) {
                    dense[id] = REMOVED;
                    size--;
                    return (V) rawPrev;
                }
                return null;
            }
            if (overflow == null) {
                return null;
            }
            V prev = overflow.remove(id);
            if (prev != null) {
                size--;
            }
            return prev;
        }

        int size() {
            return size;
        }

        boolean isEmpty() {
            return size == 0;
        }

        void clear() {
            for (int i = 0; i < activeCount; i++) {
                dense[activeIds[i]] = null;
            }
            activeCount = 0;
            size = 0;
            if (overflow != null && !overflow.isEmpty()) {
                overflow.clear();
            }
        }

        @SuppressWarnings("unchecked")
        void forEach(IntObjectConsumer<V> consumer) {
            if (size == 0) {
                return;
            }
            for (int i = 0; i < activeCount; i++) {
                int id = activeIds[i];
                Object v = dense[id];
                if (v != null && v != REMOVED) {
                    consumer.accept(id, (V) v);
                }
            }
            if (overflow != null && !overflow.isEmpty()) {
                for (Int2ObjectMap.Entry<V> e : overflow.int2ObjectEntrySet()) {
                    consumer.accept(e.getIntKey(), e.getValue());
                }
            }
        }
    }

    /** Dense array-backed entity-id long map with Int2LongOpenHashMap spillover. */
    static final class FastEntityIdLongMap {
        private static final int ARRAY_LIMIT = 262144;
        private long[] dense;
        private int[] activeIds;
        private int activeCount;
        private Int2LongOpenHashMap overflow;

        FastEntityIdLongMap(int expected) {
            int init = Math.min(ARRAY_LIMIT, Math.max(64, Integer.highestOneBit(Math.max(16, expected - 1)) << 1));
            this.dense = new long[init];
            this.activeIds = new int[Math.max(64, Math.min(4096, expected))];
        }

        void put(int id, long value) {
            if (id >= 0 && id < ARRAY_LIMIT) {
                if (id >= dense.length) {
                    int next = Math.min(ARRAY_LIMIT, Math.max(id + 1, dense.length << 1));
                    dense = java.util.Arrays.copyOf(dense, next);
                    if (next > ServerThreadOwnerPhase.highWaterEntityId) {
                        ServerThreadOwnerPhase.highWaterEntityId = next;
                    }
                }
                if (dense[id] == 0L && value != 0L) {
                    if (activeCount == activeIds.length) {
                        activeIds = java.util.Arrays.copyOf(activeIds, activeIds.length << 1);
                    }
                    activeIds[activeCount++] = id;
                }
                dense[id] = value;
                return;
            }
            if (overflow == null) {
                overflow = new Int2LongOpenHashMap(16);
            }
            overflow.put(id, value);
        }

        void clear() {
            for (int i = 0; i < activeCount; i++) {
                dense[activeIds[i]] = 0L;
            }
            activeCount = 0;
            if (overflow != null && !overflow.isEmpty()) {
                overflow.clear();
            }
        }

        long getOrDefault(int id, long fallback) {
            if (id >= 0 && id < ARRAY_LIMIT) {
                return id < dense.length ? dense[id] : fallback;
            }
            return overflow == null ? fallback : overflow.getOrDefault(id, fallback);
        }
    }
}
