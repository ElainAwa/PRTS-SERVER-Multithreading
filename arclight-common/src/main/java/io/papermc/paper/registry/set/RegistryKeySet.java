/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.set;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistryKeySet<T extends org.bukkit.Keyed> extends java.lang.Iterable<io.papermc.paper.registry.TypedKey<T>>, io.papermc.paper.registry.set.RegistrySet<T> {

    public default int size() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<io.papermc.paper.registry.TypedKey<T>> values();

    public java.util.Collection<T> resolve(org.bukkit.Registry<T> arg0);

    public boolean contains(io.papermc.paper.registry.TypedKey<T> arg0);

    public default java.util.Iterator<io.papermc.paper.registry.TypedKey<T>> iterator() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
