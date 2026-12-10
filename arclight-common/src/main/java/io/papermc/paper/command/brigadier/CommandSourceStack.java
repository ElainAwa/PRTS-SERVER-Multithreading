/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface CommandSourceStack {

    public org.bukkit.Location getLocation();

    public org.bukkit.command.CommandSender getSender();

    public org.bukkit.entity.Entity getExecutor();
}
