/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface BlockSoundGroup {

    public org.bukkit.Sound getBreakSound();

    public org.bukkit.Sound getStepSound();

    public org.bukkit.Sound getPlaceSound();

    public org.bukkit.Sound getHitSound();

    public org.bukkit.Sound getFallSound();
}
