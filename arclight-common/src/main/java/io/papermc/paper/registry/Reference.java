/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Reference<T extends org.bukkit.Keyed> extends org.bukkit.Keyed {

    public T value();

    public T valueOrNull();

    public static <T extends org.bukkit.Keyed> io.papermc.paper.registry.Reference<T> create(org.bukkit.Registry<T> arg0, org.bukkit.NamespacedKey arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
