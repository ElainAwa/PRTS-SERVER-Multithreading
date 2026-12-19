/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.paper;

import net.kyori.adventure.text.Component;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;


/**
 * Paper static methods added onto existing Bukkit types.
 * Each method uses behavior the server already has.
 */
public final class PaperTypeStatics {

    private PaperTypeStatics() {
    }

    public static long chunkKey(Location location) {
        int x = (int) Math.floor(location.getX()) >> 4;
        int z = (int) Math.floor(location.getZ()) >> 4;
        return chunkKey(x, z);
    }

    public static long chunkKey(int x, int z) {
        return ChunkPos.asLong(x, z);
    }

    public static void commandMessage(CommandSender sender, Component message) {
        Command.broadcastCommandMessage(sender, PaperJoinMessages.write(message));
    }

    public static void commandMessage(CommandSender sender, Component message, boolean sendToOps) {
        Command.broadcastCommandMessage(sender, PaperJoinMessages.write(message), sendToOps);
    }

    public static ItemStack itemOf(Material material) {
        return new ItemStack(material);
    }

    public static ItemStack itemOf(Material material, int amount) {
        return new ItemStack(material, amount);
    }
}
