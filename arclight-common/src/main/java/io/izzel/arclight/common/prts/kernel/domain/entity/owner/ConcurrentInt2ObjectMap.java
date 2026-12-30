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
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLong;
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
    private final AtomicIntegerArray pageCounts = new AtomicIntegerArray(MAX_PAGES);
    private final ConcurrentHashMap<Integer, V> delegate = new ConcurrentHashMap<>();
    private final AtomicLong mutationVersion = new AtomicLong();
    private final AtomicInteger maxPageIndex = new AtomicInteger(-1);
    private volatile boolean hasOverflowKeys;
    private volatile Object[] valuesSnapshot;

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
                V oldSlot = page.getAndSet(key & PAGE_MASK, value);
                if (oldSlot == null && value != null) {
                    pageCounts.incrementAndGet(pageIdx);
                } else if (oldSlot != null && value == null) {
                    pageCounts.decrementAndGet(pageIdx);
                }
            }
            if (value != null && pageIdx > maxPageIndex.get()) {
                maxPageIndex.accumulateAndGet(pageIdx, Math::max);
            }
        } else if (value != null) {
            hasOverflowKeys = true;
        }
        mutationVersion.incrementAndGet();
        valuesSnapshot = null;
        return previous != null ? previous : defRetValue;
    }

    @Override
    public V remove(int key) {
        if (key >= 0 && key < FAST_LIMIT) {
            int pageIdx = key >>> PAGE_SHIFT;
            AtomicReferenceArray<V> page = pages.get(pageIdx);
            if (page != null && page.getAndSet(key & PAGE_MASK, null) != null) {
                pageCounts.decrementAndGet(pageIdx);
            }
        }
        V previous = delegate.remove(key);
        if (previous != null) {
            mutationVersion.incrementAndGet();
            valuesSnapshot = null;
        }
        return previous != null ? previous : defRetValue;
    }

    @Override
    public void clear() {
        delegate.clear();
        for (int i = 0; i < MAX_PAGES; i++) {
            pages.set(i, null);
            pageCounts.set(i, 0);
        }
        mutationVersion.incrementAndGet();
        valuesSnapshot = null;
    }

    /** Returns a cached read-only snapshot array of current values, invalidated on mutation. */
    public Object[] snapshotArray() {
        return snapshotValues();
    }

    private Object[] snapshotValues() {
        Object[] snap = valuesSnapshot;
        if (snap != null) {
            return snap;
        }
        long ver = mutationVersion.get();
        Object[] built;
        if (!hasOverflowKeys) {
            int maxPage = maxPageIndex.get();
            int est = Math.max(16, delegate.size());
            Object[] buf = new Object[est + 32];
            int out = 0;
            for (int p = 0; p <= maxPage; p++) {
                int pageRemaining = pageCounts.get(p);
                if (pageRemaining <= 0) {
                    continue;
                }
                AtomicReferenceArray<V> page = pages.get(p);
                if (page == null) {
                    continue;
                }
                for (int i = 0; i < PAGE_SIZE; i++) {
                    V v = page.get(i);
                    if (v != null) {
                        if (out == buf.length) {
                            buf = java.util.Arrays.copyOf(buf, buf.length << 1);
                        }
                        buf[out++] = v;
                        if (--pageRemaining == 0) {
                            break;
                        }
                    }
                }
            }
            built = out == buf.length ? buf : java.util.Arrays.copyOf(buf, out);
        } else {
            built = delegate.values().toArray();
        }
        if (mutationVersion.get() == ver) {
            valuesSnapshot = built;
        }
        return built;
    }

    @Override
    public ObjectCollection<V> values() {
        return new AbstractObjectCollection<>() {
            @Override
            public ObjectIterator<V> iterator() {
                Object[] items = snapshotValues();
                return new ObjectIterator<>() {
                    private int idx;
                    private V last;

                    @Override
                    public boolean hasNext() {
                        return idx < items.length;
                    }

                    @Override
                    @SuppressWarnings("unchecked")
                    public V next() {
                        if (idx >= items.length) {
                            throw new NoSuchElementException();
                        }
                        last = (V) items[idx++];
                        return last;
                    }

                    @Override
                    public void remove() {
                        if (last == null) {
                            throw new IllegalStateException();
                        }
                        V target = last;
                        last = null;
                        if (delegate.values().remove(target)) {
                            mutationVersion.incrementAndGet();
                            valuesSnapshot = null;
                        }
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
