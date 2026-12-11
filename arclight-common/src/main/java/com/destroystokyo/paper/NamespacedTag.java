/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class NamespacedTag implements com.destroystokyo.paper.Namespaced {
    public static final java.lang.String MINECRAFT = "minecraft";
    public static final java.lang.String BUKKIT = "bukkit";

    public NamespacedTag(java.lang.String arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public NamespacedTag(org.bukkit.plugin.Plugin arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getNamespace() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.destroystokyo.paper.NamespacedTag randomKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.destroystokyo.paper.NamespacedTag minecraft(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
