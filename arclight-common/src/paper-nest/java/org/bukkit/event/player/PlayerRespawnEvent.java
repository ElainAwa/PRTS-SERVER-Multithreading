/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.event.player;

/**
 * Nest host for the paper respawn flags. The host class is not shipped.
 */
public class PlayerRespawnEvent {

    public enum RespawnFlag {
        BED_SPAWN,
        ANCHOR_SPAWN,
        END_PORTAL
    }
}
