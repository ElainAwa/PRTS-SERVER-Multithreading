/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.event;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class RegistryEvents {
    public static final io.papermc.paper.registry.event.RegistryEventProvider<org.bukkit.GameEvent, io.papermc.paper.registry.data.GameEventRegistryEntry.Builder> GAME_EVENT = null;
    public static final io.papermc.paper.registry.event.RegistryEventProvider<org.bukkit.enchantments.Enchantment, io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder> ENCHANTMENT = null;

    private RegistryEvents() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
