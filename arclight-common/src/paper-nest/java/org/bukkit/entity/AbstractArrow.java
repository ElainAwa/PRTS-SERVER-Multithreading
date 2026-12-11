/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.entity;

/**
 * Nest host for the paper pickup rule. The host class is not shipped.
 */
public class AbstractArrow {

    public enum PickupRule {
        DISALLOWED,
        ALLOWED,
        CREATIVE_ONLY
    }
}
