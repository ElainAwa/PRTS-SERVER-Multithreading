/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.data;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface GameEventRegistryEntry {

    public int range();

    public interface Builder extends io.papermc.paper.registry.data.GameEventRegistryEntry, io.papermc.paper.registry.RegistryBuilder<org.bukkit.GameEvent> {

        public io.papermc.paper.registry.data.GameEventRegistryEntry.Builder range(int arg0);
    }
}
