/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.event.player;

/**
 * Nest host for the paper quit reasons. The host class is not shipped.
 */
public class PlayerQuitEvent {

    public enum QuitReason {
        DISCONNECTED,
        KICKED,
        TIMED_OUT,
        ERRONEOUS_STATE
    }
}
