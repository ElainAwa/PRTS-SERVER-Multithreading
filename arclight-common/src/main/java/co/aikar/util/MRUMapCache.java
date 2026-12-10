/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class MRUMapCache<K, V> extends java.util.AbstractMap<K, V> {
    final java.util.Map<K, V> backingMap = null;
    java.lang.Object cacheKey;
    V cacheValue;

    public MRUMapCache(java.util.Map<K, V> arg0) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int size() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isEmpty() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean containsKey(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean containsValue(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public V get(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public V put(K arg0, V arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public V remove(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void putAll(java.util.Map<? extends K, ? extends V> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void clear() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<K> keySet() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<V> values() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<java.util.Map.Entry<K, V>> entrySet() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> of(java.util.Map<K, V> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
