/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import it.unimi.dsi.fastutil.longs.AbstractLong2ObjectMap;
import it.unimi.dsi.fastutil.longs.AbstractLongSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.AbstractObjectSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe fastutil primitive long map and set adapters backed by ConcurrentHashMap. */
public final class PrtsConcurrentLongCollections {

    private PrtsConcurrentLongCollections() {
    }

    /** Creates a concurrent Long2ObjectMap supporting lock-free reads and safe concurrent rehash. */
    public static <V> Long2ObjectMap<V> newConcurrentLong2ObjectMap(int initialCapacity) {
        return new ConcurrentLong2ObjectMap<>(initialCapacity);
    }

    /** Creates a concurrent LongSet supporting lock-free containment checks and safe mutations. */
    public static LongSet newConcurrentLongSet(int initialCapacity) {
        return new ConcurrentLongSet(initialCapacity);
    }

    private static final class ConcurrentLong2ObjectMap<V> extends AbstractLong2ObjectMap<V> {

        private final ConcurrentHashMap<Long, V> delegate;

        ConcurrentLong2ObjectMap(int initialCapacity) {
            this.delegate = new ConcurrentHashMap<>(Math.max(16, initialCapacity));
        }

        @Override
        public V get(long key) {
            V value = this.delegate.get(key);
            return value != null ? value : this.defRetValue;
        }

        @Override
        public V put(long key, V value) {
            if (value == null) {
                V prev = this.delegate.remove(key);
                return prev != null ? prev : this.defRetValue;
            }
            V prev = this.delegate.put(key, value);
            return prev != null ? prev : this.defRetValue;
        }

        @Override
        public V remove(long key) {
            V prev = this.delegate.remove(key);
            return prev != null ? prev : this.defRetValue;
        }

        @Override
        public boolean containsKey(long key) {
            return this.delegate.containsKey(key);
        }

        @Override
        public int size() {
            return this.delegate.size();
        }

        @Override
        public void clear() {
            this.delegate.clear();
        }

        @Override
        public ObjectSet<Entry<V>> long2ObjectEntrySet() {
            return new AbstractObjectSet<>() {
                @Override
                public ObjectIterator<Entry<V>> iterator() {
                    Iterator<Map.Entry<Long, V>> it = delegate.entrySet().iterator();
                    return new ObjectIterator<>() {
                        @Override
                        public boolean hasNext() {
                            return it.hasNext();
                        }

                        @Override
                        public Entry<V> next() {
                            Map.Entry<Long, V> e = it.next();
                            return new BasicEntry<>(e.getKey(), e.getValue());
                        }

                        @Override
                        public void remove() {
                            it.remove();
                        }
                    };
                }

                @Override
                public int size() {
                    return delegate.size();
                }
            };
        }
    }

    private static final class ConcurrentLongSet extends AbstractLongSet {

        private final ConcurrentHashMap.KeySetView<Long, Boolean> delegate;

        ConcurrentLongSet(int initialCapacity) {
            this.delegate = ConcurrentHashMap.newKeySet(Math.max(16, initialCapacity));
        }

        @Override
        public boolean add(long k) {
            return this.delegate.add(k);
        }

        @Override
        public boolean remove(long k) {
            return this.delegate.remove(k);
        }

        @Override
        public boolean contains(long k) {
            return this.delegate.contains(k);
        }

        @Override
        public int size() {
            return this.delegate.size();
        }

        @Override
        public void clear() {
            this.delegate.clear();
        }

        @Override
        public LongIterator iterator() {
            Iterator<Long> it = this.delegate.iterator();
            return new LongIterator() {
                @Override
                public long nextLong() {
                    return it.next();
                }

                @Override
                public boolean hasNext() {
                    return it.hasNext();
                }

                @Override
                public void remove() {
                    it.remove();
                }
            };
        }
    }
}
