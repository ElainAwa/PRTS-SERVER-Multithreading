/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class Counter<T> extends com.google.common.collect.ForwardingMap<T, java.lang.Long> {

    public Counter() {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long decrement(T arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long increment(T arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long decrement(T arg0, long arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long increment(T arg0, long arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long getCount(T arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected java.util.Map<T, java.lang.Long> delegate() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
