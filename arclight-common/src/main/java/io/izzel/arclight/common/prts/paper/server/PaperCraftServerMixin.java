/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.server;

import com.destroystokyo.paper.profile.PlayerProfile;
import io.izzel.arclight.common.bridge.core.server.MinecraftServerBridge;
import io.izzel.arclight.common.prts.support.PaperGameEventTag;
import io.izzel.arclight.common.prts.support.PaperGameProfile;
import io.izzel.arclight.common.prts.support.PaperJoinMessages;
import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableList;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.tags.TagKey;
import org.bukkit.Bukkit;
import org.bukkit.GameEvent;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandMap;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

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

    // CraftBukkit getTag does not know Paper's game-event registry, and Tag.<clinit> asks for those tags.
    @Inject(method = "getTag", at = @At("HEAD"), cancellable = true, remap = false)
    private <T extends org.bukkit.Keyed> void paper$gameEventTag(
            String registry,
            NamespacedKey tag,
            Class<T> clazz,
            CallbackInfoReturnable<org.bukkit.Tag<T>> cir
    ) {
        if (!"game_events".equals(registry)) {
            return;
        }
        Preconditions.checkArgument(tag != null, "NamespacedKey tag cannot be null");
        Preconditions.checkArgument(clazz != null, "Class clazz cannot be null");
        Preconditions.checkArgument(clazz == GameEvent.class, "Game event namespace (%s) must have game event type",
            clazz.getName());
        ResourceLocation key = CraftNamespacedKey.toMinecraft(tag);
        TagKey<net.minecraft.world.level.gameevent.GameEvent> tagKey = TagKey.create(Registries.GAME_EVENT, key);
        if (BuiltInRegistries.GAME_EVENT.getTag(tagKey).isPresent()) {
            cir.setReturnValue((org.bukkit.Tag<T>) new PaperGameEventTag(BuiltInRegistries.GAME_EVENT, tagKey));
        } else {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "getTags", at = @At("HEAD"), cancellable = true, remap = false)
    private <T extends org.bukkit.Keyed> void paper$gameEventTags(
            String registry,
            Class<T> clazz,
            CallbackInfoReturnable<Iterable<org.bukkit.Tag<T>>> cir
    ) {
        if (!"game_events".equals(registry)) {
            return;
        }
        Preconditions.checkArgument(clazz != null, "Class clazz cannot be null");
        Preconditions.checkArgument(clazz == GameEvent.class, "Game event namespace (%s) must have game event type",
            clazz.getName());
        cir.setReturnValue(BuiltInRegistries.GAME_EVENT.getTags()
            .map(pair -> (org.bukkit.Tag<T>) new PaperGameEventTag(BuiltInRegistries.GAME_EVENT, pair.getFirst()))
            .collect(ImmutableList.toImmutableList()));
    }
}
