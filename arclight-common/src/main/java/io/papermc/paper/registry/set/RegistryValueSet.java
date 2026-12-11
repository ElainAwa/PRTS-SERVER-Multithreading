/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.set;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistryValueSet<T> extends java.lang.Iterable<T>, io.papermc.paper.registry.set.RegistrySet<T> {

    public default int size() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<T> values();

    public default java.util.Iterator<T> iterator() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
