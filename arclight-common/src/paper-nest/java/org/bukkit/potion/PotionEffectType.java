/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.potion;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/**
 * Nest host for the paper effect categories. The host class is not shipped.
 */
public class PotionEffectType {

    public enum Category {
        BENEFICIAL,
        HARMFUL,
        NEUTRAL;

        public TextColor getColor() {
            if (this == HARMFUL) {
                return NamedTextColor.RED;
            }
            return NamedTextColor.BLUE;
        }
    }
}
