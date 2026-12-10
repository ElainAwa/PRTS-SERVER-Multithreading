/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface TypedKey<T> extends net.kyori.adventure.key.Keyed {

    public net.kyori.adventure.key.Key key();

    public io.papermc.paper.registry.RegistryKey<T> registryKey();

    public static <T> io.papermc.paper.registry.TypedKey<T> create(io.papermc.paper.registry.RegistryKey<T> arg0, net.kyori.adventure.key.Key arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
