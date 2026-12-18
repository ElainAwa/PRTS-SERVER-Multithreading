/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import io.izzel.arclight.common.bridge.core.server.MinecraftServerBridge;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandMap;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.UUID;

/**
 * Paper static methods added onto {@code org.bukkit.Bukkit}.
 * Each method reads server data that already exists.
 */
public final class PaperBukkitStatics {

    private PaperBukkitStatics() {
    }

    public static String getMinecraftVersion() {
        return craft().getServer().getServerVersion();
    }

    public static World getWorld(NamespacedKey key) {
        return findWorld(key.getNamespace(), key.getKey());
    }

    public static World getWorld(Key key) {
        return findWorld(key.namespace(), key.value());
    }

    public static int broadcast(Component message) {
        return Bukkit.getServer().broadcastMessage(PaperJoinMessages.write(message));
    }

    public static int broadcast(Component message, String permission) {
        return Bukkit.getServer().broadcast(PaperJoinMessages.write(message), permission);
    }

    public static Inventory createInventory(InventoryHolder holder, InventoryType type, Component title) {
        return Bukkit.getServer().createInventory(holder, type, PaperJoinMessages.write(title));
    }

    public static Inventory createInventory(InventoryHolder holder, int size, Component title)
            throws IllegalArgumentException {
        return Bukkit.getServer().createInventory(holder, size, PaperJoinMessages.write(title));
    }

    public static Component motd() {
        return PaperJoinMessages.read(Bukkit.getServer().getMotd());
    }

    public static Component shutdownMessage() {
        return PaperJoinMessages.read(Bukkit.getServer().getShutdownMessage());
    }

    public static double[] getTPS() {
        return minecraft().bridge$recentTps();
    }

    public static CommandMap getCommandMap() {
        return craft().getCommandMap();
    }

    public static PlayerProfile createProfile(UUID uuid) {
        return new PaperGameProfile(new CraftPlayerProfile(uuid, null));
    }

    public static PlayerProfile createProfile(String name) {
        return new PaperGameProfile(new CraftPlayerProfile(null, name));
    }

    public static PlayerProfile createProfile(UUID uuid, String name) {
        return new PaperGameProfile(new CraftPlayerProfile(uuid, name));
    }

    public static int getCurrentTick() {
        return minecraft().bridge$currentTick();
    }

    public static boolean isStopping() {
        return minecraft().bridge$hasStopped();
    }

    private static CraftServer craft() {
        return (CraftServer) Bukkit.getServer();
    }

    private static MinecraftServerBridge minecraft() {
        return (MinecraftServerBridge) craft().getServer();
    }

    private static World findWorld(String namespace, String value) {
        for (World world : Bukkit.getServer().getWorlds()) {
            NamespacedKey key = world.getKey();
            if (namespace.equals(key.getNamespace()) && value.equals(key.getKey())) {
                return world;
            }
        }
        return null;
    }
}
