/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.paper;

import net.kyori.adventure.text.Component;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.WorldCreator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Collection;

/**
 * Paper static methods added onto existing Bukkit types.
 * A method reads existing behavior when that behavior is already here. Otherwise it throws.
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

    public static long blockKey(int x, int y, int z) {
        return unsupported();
    }

    public static int blockKeyX(long key) {
        return unsupported();
    }

    public static int blockKeyY(long key) {
        return unsupported();
    }

    public static int blockKeyZ(long key) {
        return unsupported();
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

    public static ItemStack itemEmpty() {
        return unsupported();
    }

    public static ItemStack itemFromBytes(byte[] bytes) {
        return unsupported();
    }

    public static byte[] itemsToBytes(Collection<ItemStack> items) {
        return unsupported();
    }

    public static byte[] itemsToBytes(ItemStack[] items) {
        return unsupported();
    }

    public static ItemStack[] itemsFromBytes(byte[] bytes) {
        return unsupported();
    }

    public static RecipeChoice recipeEmpty() {
        return unsupported();
    }

    public static WorldCreator worldOfNameAndKey(String name, NamespacedKey key) {
        return unsupported();
    }

    public static WorldCreator worldOfKey(NamespacedKey key) {
        return unsupported();
    }

    public static boolean legacyPlugin(Plugin plugin) {
        return unsupported();
    }

    public static EventExecutor eventExecutor(Method method, Class<? extends Event> eventClass) {
        return unsupported();
    }

    public static HandlerList vehicleHandlers() {
        return unsupported();
    }

    private static <T> T unsupported() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
