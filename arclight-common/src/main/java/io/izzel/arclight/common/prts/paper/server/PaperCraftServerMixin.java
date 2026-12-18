/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.server;

import com.destroystokyo.paper.profile.PlayerProfile;
import io.izzel.arclight.common.bridge.core.server.MinecraftServerBridge;
import io.izzel.arclight.common.prts.paper.chat.PaperJoinMessages;
import io.izzel.arclight.common.prts.paper.profile.PaperGameProfile;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.minecraft.server.dedicated.DedicatedServer;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandMap;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.UUID;

@Mixin(value = CraftServer.class, remap = false)
public abstract class PaperCraftServerMixin {

    @Shadow
    public abstract DedicatedServer getServer();

    public String getMinecraftVersion() {
        return this.getServer().getServerVersion();
    }

    public CommandMap getCommandMap() {
        return ((CraftServer) (Object) this).getCommandMap();
    }

    public World getWorld(Key key) {
        for (World world : Bukkit.getServer().getWorlds()) {
            NamespacedKey worldKey = world.getKey();
            if (key.namespace().equals(worldKey.getNamespace()) && key.value().equals(worldKey.getKey())) {
                return world;
            }
        }
        return null;
    }

    public int broadcast(Component message) {
        return Bukkit.getServer().broadcastMessage(PaperJoinMessages.write(message));
    }

    public int broadcast(Component message, String permission) {
        return Bukkit.getServer().broadcast(PaperJoinMessages.write(message), permission);
    }

    public Inventory createInventory(InventoryHolder holder, InventoryType type, Component title) {
        return Bukkit.getServer().createInventory(holder, type, PaperJoinMessages.write(title));
    }

    public Inventory createInventory(InventoryHolder holder, int size, Component title) {
        return Bukkit.getServer().createInventory(holder, size, PaperJoinMessages.write(title));
    }

    public Component motd() {
        return PaperJoinMessages.read(Bukkit.getServer().getMotd());
    }

    public void motd(Component motd) {
        ((CraftServer) (Object) this).setMotd(PaperJoinMessages.write(motd));
    }

    public Component shutdownMessage() {
        return PaperJoinMessages.read(Bukkit.getServer().getShutdownMessage());
    }

    public double[] getTPS() {
        return ((MinecraftServerBridge) this.getServer()).bridge$recentTps();
    }

    public PlayerProfile createProfile(UUID uuid) {
        return new PaperGameProfile(new CraftPlayerProfile(uuid, null));
    }

    public PlayerProfile createProfile(String name) {
        return new PaperGameProfile(new CraftPlayerProfile(null, name));
    }

    public PlayerProfile createProfile(UUID uuid, String name) {
        return new PaperGameProfile(new CraftPlayerProfile(uuid, name));
    }

    public int getCurrentTick() {
        return ((MinecraftServerBridge) this.getServer()).bridge$currentTick();
    }

    public boolean isStopping() {
        return ((MinecraftServerBridge) this.getServer()).bridge$hasStopped();
    }
}
