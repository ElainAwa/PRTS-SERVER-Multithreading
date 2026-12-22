/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.server;

import com.destroystokyo.paper.profile.PlayerProfile;
import io.izzel.arclight.common.bridge.core.server.MinecraftServerBridge;
import io.izzel.arclight.common.prts.papersupport.PaperAdventure;
import io.izzel.arclight.common.prts.papersupport.PaperGameEventTag;
import io.izzel.arclight.common.prts.papersupport.PaperGameProfile;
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
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.server.BroadcastMessageEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.PluginLoadOrder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashSet;
import java.util.Set;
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
        return this.broadcast(message, org.bukkit.Server.BROADCAST_CHANNEL_USERS);
    }

    public int broadcast(Component message, String permission) {
        Component outgoing = message == null ? Component.empty() : message;
        Set<CommandSender> recipients = new HashSet<>();
        for (Permissible permissible : Bukkit.getPluginManager().getPermissionSubscriptions(permission)) {
            if (permissible instanceof CommandSender sender && sender.hasPermission(permission)) {
                recipients.add(sender);
            }
        }
        BroadcastMessageEvent event = new BroadcastMessageEvent(!Bukkit.isPrimaryThread(), outgoing, recipients);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return 0;
        }
        outgoing = event.message() == null ? Component.empty() : event.message();
        net.minecraft.network.chat.Component vanilla = PaperAdventure.toVanilla(outgoing);
        String text = PaperAdventure.writeText(outgoing);
        for (CommandSender recipient : recipients) {
            if (recipient instanceof CraftPlayer player) {
                player.getHandle().sendSystemMessage(vanilla);
            } else {
                recipient.sendMessage(text);
            }
        }
        return recipients.size();
    }

    public Inventory createInventory(InventoryHolder holder, InventoryType type, Component title) {
        return Bukkit.getServer().createInventory(holder, type, PaperAdventure.writeText(title));
    }

    public Inventory createInventory(InventoryHolder holder, int size, Component title) {
        return Bukkit.getServer().createInventory(holder, size, PaperAdventure.writeText(title));
    }

    public Component motd() {
        Component read = PaperAdventure.readText(Bukkit.getServer().getMotd());
        return read == null ? Component.empty() : read;
    }

    public void motd(Component motd) {
        ((CraftServer) (Object) this).setMotd(PaperAdventure.writeText(motd));
    }

    public Component shutdownMessage() {
        Component read = PaperAdventure.readText(Bukkit.getServer().getShutdownMessage());
        return read == null ? Component.empty() : read;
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

    public io.papermc.paper.datapack.DatapackManager getDatapackManager() {
        return new io.izzel.arclight.common.prts.papersupport.PaperDatapackManager(this.getServer().getPackRepository());
    }

    // Paper fires command registration after every plugin has finished enabling.
    @Inject(method = "enablePlugins", at = @At("RETURN"), remap = false)
    private void paper$commandsLifecycle(PluginLoadOrder order, CallbackInfo ci) {
        if (order == PluginLoadOrder.POSTWORLD) {
            io.izzel.arclight.common.prts.papersupport.PaperPluginLifecycleManager.fireCommands();
            org.bukkit.plugin.Plugin[] plugins = org.bukkit.Bukkit.getPluginManager() != null
                ? org.bukkit.Bukkit.getPluginManager().getPlugins() : new org.bukkit.plugin.Plugin[0];
            int paperCount = 0;
            for (org.bukkit.plugin.Plugin plugin : plugins) {
                if (plugin != null && io.izzel.arclight.common.prts.papersupport.PaperPluginLoaderRuntime
                        .isPaperPlugin(plugin.getName())) {
                    paperCount++;
                }
            }
            io.izzel.arclight.common.prts.support.PrtsStartupLog.logPluginBridge(
                plugins.length, paperCount, Math.max(0, plugins.length - paperCount));
        }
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
