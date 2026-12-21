/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Charsets;
import com.google.common.base.Preconditions;
import com.mojang.authlib.GameProfile;
import io.izzel.arclight.common.bridge.core.server.MinecraftServerBridge;
import io.izzel.arclight.common.bridge.core.server.dedicated.DedicatedServerBridge;
import com.destroystokyo.paper.entity.ai.MobGoals;
import io.papermc.paper.ban.BanListType;
import io.papermc.paper.math.Position;
import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import net.kyori.adventure.text.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.map.CraftMapCursor;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.generator.structure.StructureType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.Recipe;
import org.bukkit.map.MapCursor;
import org.bukkit.map.MapView;
import org.bukkit.potion.PotionBrewer;
import org.bukkit.util.StructureSearchResult;

import java.io.File;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

public final class PaperServers {

    private static final String DEFAULT_PERMISSION_MESSAGE =
        "I'm sorry, but you do not have permission to perform this command. "
            + "Please contact the server administrators if you believe that this is in error.";
    private static final MobGoals MOB_GOALS = new PaperMobGoals();

    private PaperServers() {
    }

    public static boolean addRecipe(CraftServer server, Recipe recipe, boolean resendRecipes) {
        boolean added = server.addRecipe(recipe);
        if (added && resendRecipes) {
            updateRecipes(server);
        }
        return added;
    }

    public static boolean removeRecipe(CraftServer server, org.bukkit.NamespacedKey recipeKey, boolean resendRecipes) {
        boolean removed = server.removeRecipe(recipeKey);
        if (removed && resendRecipes) {
            updateRecipes(server);
        }
        return removed;
    }

    public static CommandSender createCommandSender(Consumer<? super Component> feedback) {
        Preconditions.checkArgument(feedback != null, "feedback cannot be null");
        return new PaperCommandSender(feedback);
    }

    public static ItemStack createExplorerMap(
            World world,
            Location location,
            StructureType structureType,
            MapCursor.Type mapIcon,
            int radius,
            boolean findUnexplored
    ) {
        Preconditions.checkArgument(world != null, "World cannot be null");
        Preconditions.checkArgument(location != null, "Location cannot be null");
        Preconditions.checkArgument(structureType != null, "StructureType cannot be null");
        Preconditions.checkArgument(mapIcon != null, "mapIcon cannot be null");
        StructureSearchResult found = world.locateNearestStructure(location, structureType, radius, findUnexplored);
        if (found == null) {
            return null;
        }
        Location structureLocation = found.getLocation();
        BlockPos structurePosition = new BlockPos(
            structureLocation.getBlockX(),
            structureLocation.getBlockY(),
            structureLocation.getBlockZ()
        );
        net.minecraft.server.level.ServerLevel handle = ((CraftWorld) world).getHandle();
        net.minecraft.world.item.ItemStack stack = MapItem.create(
            handle,
            structurePosition.getX(),
            structurePosition.getZ(),
            MapView.Scale.NORMAL.getValue(),
            true,
            true
        );
        MapItem.renderBiomePreviewMap(handle, stack);
        MapItemSavedData.addTargetDecoration(
            stack,
            structurePosition,
            "+",
            CraftMapCursor.CraftType.bukkitToMinecraftHolder(mapIcon)
        );
        return CraftItemStack.asBukkitCopy(stack);
    }

    public static Merchant createMerchant(CraftServer server, Component title) {
        return server.createMerchant(title == null ? null : PaperAdventure.writeText(title));
    }

    public static com.destroystokyo.paper.profile.PlayerProfile createProfileExact(UUID uuid, String name) {
        Player player = uuid != null ? Bukkit.getPlayer(uuid) : (name != null ? Bukkit.getPlayerExact(name) : null);
        if (player == null) {
            return new PaperGameProfile(new CraftPlayerProfile(uuid, name));
        }
        if (Objects.equals(uuid, player.getUniqueId()) && Objects.equals(name, player.getName())) {
            return new PaperGameProfile(new CraftPlayerProfile(((org.bukkit.craftbukkit.v.entity.CraftPlayer) player)
                .getHandle()
                .getGameProfile()));
        }
        CraftPlayerProfile profile = new CraftPlayerProfile(uuid, name);
        profile.buildGameProfile().getProperties().putAll(
            ((org.bukkit.craftbukkit.v.entity.CraftPlayer) player).getHandle().getGameProfile().getProperties()
        );
        return new PaperGameProfile(profile);
    }

    public static AsyncScheduler asyncScheduler() {
        return PaperSchedulers.async();
    }

    public static GlobalRegionScheduler globalScheduler() {
        return PaperSchedulers.global();
    }

    public static RegionScheduler regionScheduler() {
        return PaperSchedulers.region();
    }

    public static double averageTickTime(CraftServer server) {
        return server.getServer().getAverageTickTimeNanos() / 1_000_000.0D;
    }

    public static long[] tickTimes(CraftServer server) {
        long[] nanos = server.getServer().getTickTimesNanos();
        long[] millis = new long[nanos.length];
        for (int i = 0; i < nanos.length; i++) {
            millis[i] = nanos[i] / 1_000_000L;
        }
        return millis;
    }

    @SuppressWarnings("unchecked")
    public static <B extends BanList<E>, E> B getBanList(CraftServer server, BanListType<B> type) {
        Preconditions.checkArgument(type != null, "BanList.BanType cannot be null");
        if (type == BanListType.IP) {
            return (B) server.getBanList(BanList.Type.IP);
        }
        if (type == BanListType.PROFILE) {
            return (B) server.getBanList(BanList.Type.PROFILE);
        }
        throw new IllegalArgumentException("Unknown BanListType " + type);
    }

    public static OfflinePlayer getOfflinePlayerIfCached(CraftServer server, String name) {
        Preconditions.checkArgument(name != null, "Name cannot be null");
        Preconditions.checkArgument(!name.isEmpty(), "Name cannot be empty");
        Player online = server.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        return null;
    }

    public static String permissionMessage() {
        return DEFAULT_PERMISSION_MESSAGE;
    }

    public static Component permissionMessageComponent() {
        return PaperAdventure.readText(DEFAULT_PERMISSION_MESSAGE);
    }

    public static UUID getPlayerUniqueId(CraftServer server, String name) {
        Player player = Bukkit.getPlayerExact(name);
        if (player != null) {
            return player.getUniqueId();
        }
        GameProfile profile;
        if (server.getOnlineMode()) {
            profile = server.getServer().getProfileCache().get(name).orElse(null);
        } else {
            profile = new GameProfile(UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(Charsets.UTF_8)), name);
        }
        return profile != null ? profile.getId() : null;
    }

    public static File pluginsFolder(CraftServer server) {
        DedicatedServer dedicated = server.getServer();
        return ((DedicatedServerBridge) dedicated).bridge$pluginsFolder();
    }

    public static PotionBrewer potionBrewer() {
        return Bukkit.getPotionBrewer();
    }

    public static boolean isOwnedByCurrentRegion() {
        return Bukkit.isPrimaryThread();
    }

    public static boolean isTickingWorlds(CraftServer server) {
        MinecraftServer minecraft = server.getServer();
        return ((MinecraftServerBridge) minecraft).bridge$isTickingWorlds();
    }

    public static void updateRecipes(CraftServer server) {
        ClientboundUpdateRecipesPacket packet = new ClientboundUpdateRecipesPacket(
            server.getServer().getRecipeManager().getRecipes()
        );
        for (ServerPlayer player : server.getHandle().getPlayers()) {
            player.connection.send(packet);
        }
    }

    public static void updateResources(CraftServer server) {
        server.getHandle().reloadResources();
    }

    public static boolean isOwnedByCurrentRegion(Location location) {
        Preconditions.checkArgument(location != null, "location cannot be null");
        return isOwnedByCurrentRegion();
    }

    public static boolean isOwnedByCurrentRegion(World world, Position position) {
        Preconditions.checkArgument(world != null, "world cannot be null");
        Preconditions.checkArgument(position != null, "position cannot be null");
        return isOwnedByCurrentRegion();
    }

    public static boolean isOwnedByCurrentRegion(Entity entity) {
        Preconditions.checkArgument(entity != null, "entity cannot be null");
        return isOwnedByCurrentRegion();
    }

    public static MobGoals mobGoals() {
        return MOB_GOALS;
    }

    public static boolean reloadCommandAliases(CraftServer server) {
        return ((io.izzel.arclight.common.bridge.bukkit.CraftServerBridge) (Object) server)
            .bridge$reloadCommandAliases();
    }

    public static void reloadPermissions(CraftServer server) {
        ((io.izzel.arclight.common.bridge.bukkit.CraftServerBridge) (Object) server).bridge$reloadPermissions();
    }
}
