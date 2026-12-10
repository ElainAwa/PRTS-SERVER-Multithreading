/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.set;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record RegistryValueSetImpl<T>(io.papermc.paper.registry.RegistryKey<T> registryKey, java.util.List<T> values) implements io.papermc.paper.registry.set.RegistryValueSet<T> {

    static <T> io.papermc.paper.registry.set.RegistryValueSet<T> create(io.papermc.paper.registry.RegistryKey<T> arg0, java.lang.Iterable<? extends T> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.registry.RegistryKey<T> registryKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<T> values() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
