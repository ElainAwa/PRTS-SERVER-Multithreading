/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.entity;

/**
 * Nest host for the paper spawn reasons. The host class is not shipped.
 */
public class ExperienceOrb {

    public enum SpawnReason {
        PLAYER_DEATH,
        ENTITY_DEATH,
        FURNACE,
        BREED,
        VILLAGER_TRADE,
        FISHING,
        BLOCK_BREAK,
        CUSTOM,
        EXP_BOTTLE,
        GRINDSTONE,
        UNKNOWN
    }
}
