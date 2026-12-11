/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record ReferenceImpl<T extends org.bukkit.Keyed>(org.bukkit.Registry<T> registry, org.bukkit.NamespacedKey key) implements io.papermc.paper.registry.Reference<T> {

    public T value() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public T valueOrNull() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.NamespacedKey getKey() {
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

    public org.bukkit.Registry<T> registry() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.NamespacedKey key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
