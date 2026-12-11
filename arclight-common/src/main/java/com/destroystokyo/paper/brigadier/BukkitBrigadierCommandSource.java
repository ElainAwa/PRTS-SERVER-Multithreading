/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface BukkitBrigadierCommandSource {

    public org.bukkit.entity.Entity getBukkitEntity();

    public org.bukkit.World getBukkitWorld();

    public org.bukkit.Location getBukkitLocation();

    public org.bukkit.command.CommandSender getBukkitSender();
}
