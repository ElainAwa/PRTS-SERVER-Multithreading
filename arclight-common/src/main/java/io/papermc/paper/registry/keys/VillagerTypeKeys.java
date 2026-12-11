/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.keys;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class VillagerTypeKeys {
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Villager.Type> DESERT = null;
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Villager.Type> JUNGLE = null;
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Villager.Type> PLAINS = null;
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Villager.Type> SAVANNA = null;
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Villager.Type> SNOW = null;
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Villager.Type> SWAMP = null;
    public static final io.papermc.paper.registry.TypedKey<org.bukkit.entity.Villager.Type> TAIGA = null;

    private VillagerTypeKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
