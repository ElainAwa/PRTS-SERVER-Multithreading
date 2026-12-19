/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.event.inventory;

/**
 * Nest host for the paper close reasons. The host class is not shipped.
 */
public class InventoryCloseEvent {

    public enum Reason {
        UNKNOWN,
        TELEPORT,
        CANT_USE,
        UNLOADED,
        OPEN_NEW,
        PLAYER,
        DISCONNECT,
        DEATH,
        PLUGIN
    }
}
