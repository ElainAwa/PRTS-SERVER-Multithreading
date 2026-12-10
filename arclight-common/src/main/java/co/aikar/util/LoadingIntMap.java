/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class LoadingIntMap<V> extends it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<V> {

    public LoadingIntMap(com.google.common.base.Function<java.lang.Integer, V> arg0) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public LoadingIntMap(int arg0, com.google.common.base.Function<java.lang.Integer, V> arg1) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public LoadingIntMap(int arg0, float arg1, com.google.common.base.Function<java.lang.Integer, V> arg2) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public V get(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static abstract class Feeder<T> implements com.google.common.base.Function<T, T> {

        public Feeder() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public T apply(java.lang.Object arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public abstract T apply();
    }
}
