/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record RegistryKeyImpl<T>(net.kyori.adventure.key.Key key) implements io.papermc.paper.registry.RegistryKey<T> {
    static final java.util.Set<io.papermc.paper.registry.RegistryKey<?>> REGISTRY_KEYS = null;

    public boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static <T> io.papermc.paper.registry.RegistryKey<T> create(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static <T> io.papermc.paper.registry.RegistryKey<T> createInternal(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.key.Key key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
