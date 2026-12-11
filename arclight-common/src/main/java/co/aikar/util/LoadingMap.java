/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class LoadingMap<K, V> extends java.util.AbstractMap<K, V> {

    public LoadingMap(java.util.Map<K, V> arg0, java.util.function.Function<K, V> arg1) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> of(java.util.Map<K, V> arg0, java.util.function.Function<K, V> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newAutoMap(java.util.Map<K, V> arg0, java.lang.Class<? extends K> arg1, java.lang.Class<? extends V> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newAutoMap(java.util.Map<K, V> arg0, java.lang.Class<? extends V> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newHashAutoMap(java.lang.Class<? extends K> arg0, java.lang.Class<? extends V> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newHashAutoMap(java.lang.Class<? extends V> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newHashAutoMap(java.lang.Class<? extends K> arg0, java.lang.Class<? extends V> arg1, int arg2, float arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newHashAutoMap(java.lang.Class<? extends V> arg0, int arg1, float arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newHashMap(java.util.function.Function<K, V> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newHashMap(java.util.function.Function<K, V> arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newHashMap(java.util.function.Function<K, V> arg0, int arg1, float arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newIdentityHashMap(java.util.function.Function<K, V> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <K, V> java.util.Map<K, V> newIdentityHashMap(java.util.function.Function<K, V> arg0, int arg1) {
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

    public boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<java.util.Map.Entry<K, V>> entrySet() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public co.aikar.util.LoadingMap<K, V> clone() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static class AutoInstantiatingLoader<K, V> implements java.util.function.Function<K, V> {
        final java.lang.reflect.Constructor<? extends V> constructor = null;

        AutoInstantiatingLoader(java.lang.Class<? extends K> arg0, java.lang.Class<? extends V> arg1) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public V apply(K arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public int hashCode() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean equals(java.lang.Object arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }

    public static abstract class Feeder<T> implements java.util.function.Function<T, T> {

        public Feeder() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public T apply(java.lang.Object arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public abstract T apply();
    }
}
