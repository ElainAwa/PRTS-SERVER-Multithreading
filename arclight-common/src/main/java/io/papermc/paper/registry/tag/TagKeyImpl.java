/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.tag;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record TagKeyImpl<T>(io.papermc.paper.registry.RegistryKey<T> registryKey, net.kyori.adventure.key.Key key) implements io.papermc.paper.registry.tag.TagKey<T> {

    public java.lang.String toString() {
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

    public net.kyori.adventure.key.Key key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
