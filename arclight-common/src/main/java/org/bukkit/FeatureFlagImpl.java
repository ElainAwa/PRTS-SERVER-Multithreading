/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record FeatureFlagImpl(org.bukkit.NamespacedKey key) implements org.bukkit.FeatureFlag {
    static final java.util.Set<org.bukkit.FeatureFlag> ALL_FLAGS = null;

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

    public org.bukkit.NamespacedKey key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    record Deprecated(org.bukkit.NamespacedKey key) implements org.bukkit.FeatureFlag {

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

        public org.bukkit.NamespacedKey key() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
