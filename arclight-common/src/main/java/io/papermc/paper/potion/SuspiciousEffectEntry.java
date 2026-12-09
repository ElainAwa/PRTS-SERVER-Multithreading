/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.potion;

import org.bukkit.potion.PotionEffectType;

/**
 * One effect a suspicious stew can grant.
 */
public interface SuspiciousEffectEntry {

    PotionEffectType effect();

    int duration();

    static SuspiciousEffectEntry create(PotionEffectType effect, int duration) {
        return new SuspiciousEffectEntryImpl(effect, duration);
    }
}
