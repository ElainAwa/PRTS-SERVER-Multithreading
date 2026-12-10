/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.event.player;

/**
 * Nest host for the paper game-mode causes. The host class is not shipped.
 */
public class PlayerGameModeChangeEvent {

    public enum Cause {
        PLUGIN,
        COMMAND,
        DEFAULT_GAMEMODE,
        HARDCORE_DEATH,
        UNKNOWN
    }
}
