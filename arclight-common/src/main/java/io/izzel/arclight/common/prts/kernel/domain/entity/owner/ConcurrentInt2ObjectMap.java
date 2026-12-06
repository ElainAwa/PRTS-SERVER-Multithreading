/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import it.unimi.dsi.fastutil.ints.AbstractInt2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.AbstractObjectCollection;
import it.unimi.dsi.fastutil.objects.AbstractObjectSet;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Thread-safe fastutil Int2ObjectMap with a wait-free paged array fast path for dense non-negative
 * entity IDs and a ConcurrentHashMap backing store for iteration and out-of-range keys. */
public final class ConcurrentInt2ObjectMap<V> extends AbstractInt2ObjectMap<V> {

    private static final int PAGE_SHIFT = 10;
    private static final int PAGE_SIZE = 1 << PAGE_SHIFT;
    private static final int PAGE_MASK = PAGE_SIZE - 1;
    private static final int MAX_PAGES = 1024;
    private static final int FAST_LIMIT = MAX_PAGES << PAGE_SHIFT;

    private final AtomicReferenceArray<AtomicReferenceArray<V>> pages =
        new AtomicReferenceArray<>(MAX_PAGES);
    private final ConcurrentHashMap<Integer, V> delegate = new ConcurrentHashMap<>();

    @Override
    public int size() {
        return delegate.size();
    }

    @Override
    public boolean isEmpty() {
        return delegate.isEmpty();
    }

    @Override
    public boolean containsKey(int key) {
        if (key >= 0 && key < FAST_LIMIT) {
            AtomicReferenceArray<V> page = pages.get(key >>> PAGE_SHIFT);
            return page != null && page.get(key & PAGE_MASK) != null;
        }
        return delegate.containsKey(key);
    }

    @Override
    public V get(int key) {
        if (key >= 0 && key < FAST_LIMIT) {
            AtomicReferenceArray<V> page = pages.get(key >>> PAGE_SHIFT);
            V value = page == null ? null : page.get(key & PAGE_MASK);
            return value != null ? value : defRetValue;
        }
        V value = delegate.get(key);
        return value != null ? value : defRetValue;
    }

    @Override
    public V put(int key, V value) {
        V previous = value == null ? delegate.remove(key) : delegate.put(key, value);
        if (key >= 0 && key < FAST_LIMIT) {
            int pageIdx = key >>> PAGE_SHIFT;
            AtomicReferenceArray<V> page = pages.get(pageIdx);
            if (page == null && value != null) {
                AtomicReferenceArray<V> created = new AtomicReferenceArray<>(PAGE_SIZE);
                page = pages.compareAndSet(pageIdx, null, created) ? created : pages.get(pageIdx);
            }
            if (page != null) {
                page.set(key & PAGE_MASK, value);
            }
        }
        return previous != null ? previous : defRetValue;
    }

    @Override
    public V remove(int key) {
        if (key >= 0 && key < FAST_LIMIT) {
            AtomicReferenceArray<V> page = pages.get(key >>> PAGE_SHIFT);
            if (page != null) {
                page.set(key & PAGE_MASK, null);
            }
        }
        V previous = delegate.remove(key);
        return previous != null ? previous : defRetValue;
    }

    @Override
    public void clear() {
        delegate.clear();
        for (int i = 0; i < MAX_PAGES; i++) {
            pages.set(i, null);
        }
    }

    @Override
    public ObjectCollection<V> values() {
        return new AbstractObjectCollection<>() {
            @Override
            public ObjectIterator<V> iterator() {
                Iterator<V> it = delegate.values().iterator();
                return new ObjectIterator<>() {
                    @Override
                    public boolean hasNext() {
                        return it.hasNext();
                    }

                    @Override
                    public V next() {
                        return it.next();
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

            @Override
            public boolean contains(Object value) {
                return value != null && delegate.containsValue(value);
            }
        };
    }

    @Override
    public ObjectSet<Int2ObjectMap.Entry<V>> int2ObjectEntrySet() {
        return new AbstractObjectSet<>() {
            @Override
            public ObjectIterator<Int2ObjectMap.Entry<V>> iterator() {
                Iterator<Map.Entry<Integer, V>> it = delegate.entrySet().iterator();
                return new ObjectIterator<>() {
                    @Override
                    public boolean hasNext() {
                        return it.hasNext();
                    }

                    @Override
                    public Int2ObjectMap.Entry<V> next() {
                        Map.Entry<Integer, V> entry = it.next();
                        return new BasicEntry<>(entry.getKey(), entry.getValue());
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
