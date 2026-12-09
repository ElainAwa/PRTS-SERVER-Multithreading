/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.enchantments;

/**
 * The weight used when an enchantment is chosen.
 */
public enum EnchantmentRarity {
    COMMON(10),
    UNCOMMON(5),
    RARE(2),
    VERY_RARE(1);

    private final int weight;

    EnchantmentRarity(int weight) {
        this.weight = weight;
    }

    public int getWeight() {
        return this.weight;
    }
}
