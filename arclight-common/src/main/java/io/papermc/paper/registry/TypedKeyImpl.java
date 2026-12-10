/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record TypedKeyImpl<T>(net.kyori.adventure.key.Key key, io.papermc.paper.registry.RegistryKey<T> registryKey) implements io.papermc.paper.registry.TypedKey<T> {

    public final java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.key.Key key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.registry.RegistryKey<T> registryKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
