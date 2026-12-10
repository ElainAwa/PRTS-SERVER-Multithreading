/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.set;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record RegistryKeySetImpl<T extends org.bukkit.Keyed>(io.papermc.paper.registry.RegistryKey<T> registryKey, java.util.List<io.papermc.paper.registry.TypedKey<T>> values) implements io.papermc.paper.registry.set.RegistryKeySet<T> {

    static <T extends org.bukkit.Keyed> io.papermc.paper.registry.set.RegistryKeySet<T> create(io.papermc.paper.registry.RegistryKey<T> arg0, java.lang.Iterable<? extends T> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean contains(io.papermc.paper.registry.TypedKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<T> resolve(org.bukkit.Registry<T> arg0) {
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

    public java.util.List<io.papermc.paper.registry.TypedKey<T>> values() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
