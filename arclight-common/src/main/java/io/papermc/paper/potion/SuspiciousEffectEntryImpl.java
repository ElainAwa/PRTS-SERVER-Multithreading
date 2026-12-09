/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.potion;

import org.bukkit.potion.PotionEffectType;

record SuspiciousEffectEntryImpl(PotionEffectType effect, int duration) implements SuspiciousEffectEntry {
}
