/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.event.weather;

/**
 * Nest host for the paper thunder causes. The host class is not shipped.
 */
public class ThunderChangeEvent {

    public enum Cause {
        COMMAND,
        NATURAL,
        SLEEP,
        PLUGIN,
        UNKNOWN
    }
}
