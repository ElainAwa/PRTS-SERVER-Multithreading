/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.tag;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface TagKey<T> extends net.kyori.adventure.key.Keyed {

    public static <T> io.papermc.paper.registry.tag.TagKey<T> create(io.papermc.paper.registry.RegistryKey<T> arg0, net.kyori.adventure.key.Key arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.registry.RegistryKey<T> registryKey();
}
