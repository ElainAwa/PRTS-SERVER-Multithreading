/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.utils;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class CachedSizeConcurrentLinkedQueue<E> extends java.util.concurrent.ConcurrentLinkedQueue<E> {

    public CachedSizeConcurrentLinkedQueue() {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean add(E arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public E poll() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int size() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
