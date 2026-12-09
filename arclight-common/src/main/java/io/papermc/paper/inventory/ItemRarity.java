/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.inventory;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/**
 * The rarity color shown for an item name.
 */
public enum ItemRarity {
    COMMON(NamedTextColor.WHITE),
    UNCOMMON(NamedTextColor.YELLOW),
    RARE(NamedTextColor.AQUA),
    EPIC(NamedTextColor.LIGHT_PURPLE);

    final TextColor color;

    ItemRarity(TextColor color) {
        this.color = color;
    }

    public TextColor getColor() {
        return this.color;
    }
}
