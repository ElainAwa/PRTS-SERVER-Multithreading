/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistryAccess {

    public static io.papermc.paper.registry.RegistryAccess registryAccess() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <T extends org.bukkit.Keyed> org.bukkit.Registry<T> getRegistry(java.lang.Class<T> arg0);

    public <T extends org.bukkit.Keyed> org.bukkit.Registry<T> getRegistry(io.papermc.paper.registry.RegistryKey<T> arg0);
}
