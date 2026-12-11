/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.set;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistrySet<T> {

    public static <T extends org.bukkit.Keyed> io.papermc.paper.registry.set.RegistryKeySet<T> keySetFromValues(io.papermc.paper.registry.RegistryKey<T> arg0, java.lang.Iterable<? extends T> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T extends org.bukkit.Keyed> io.papermc.paper.registry.set.RegistryKeySet<T> keySet(io.papermc.paper.registry.RegistryKey<T> arg0, io.papermc.paper.registry.TypedKey<T>... arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T extends org.bukkit.Keyed> io.papermc.paper.registry.set.RegistryKeySet<T> keySet(io.papermc.paper.registry.RegistryKey<T> arg0, java.lang.Iterable<io.papermc.paper.registry.TypedKey<T>> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.registry.RegistryKey<T> registryKey();

    public int size();

    public default boolean isEmpty() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
