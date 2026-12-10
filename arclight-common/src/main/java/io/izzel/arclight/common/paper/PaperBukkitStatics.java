/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.paper;

import com.destroystokyo.paper.entity.ai.MobGoals;
import com.destroystokyo.paper.profile.PlayerProfile;
import io.papermc.paper.ban.BanListType;
import io.papermc.paper.datapack.DatapackManager;
import io.papermc.paper.math.Position;
import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.md_5.bungee.api.chat.BaseComponent;
import org.bukkit.BanList;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.generator.structure.StructureType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.Recipe;
import org.bukkit.map.MapCursor;
import org.bukkit.potion.PotionBrewer;

import java.io.File;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Paper static methods added onto {@code org.bukkit.Bukkit}.
 * Each one throws until it reads data the server already has.
 */
public final class PaperBukkitStatics {

    private PaperBukkitStatics() {
    }

    public static File getPluginsFolder() {
        return unsupported();
    }

    public static String getVersionMessage() {
        return unsupported();
    }

    public static String getMinecraftVersion() {
        return unsupported();
    }

    public static void broadcast(BaseComponent component) {
        unsupported();
    }

    public static void broadcast(BaseComponent... components) {
        unsupported();
    }

    public static UUID getPlayerUniqueId(String name) {
        return unsupported();
    }

    public static boolean isTickingWorlds() {
        return unsupported();
    }

    public static World getWorld(NamespacedKey key) {
        return unsupported();
    }

    public static World getWorld(Key key) {
        return unsupported();
    }

    public static ItemStack createExplorerMap(World world, Location location, StructureType type,
            MapCursor.Type cursor) {
        return unsupported();
    }

    public static ItemStack createExplorerMap(World world, Location location, StructureType type, MapCursor.Type cursor,
            int radius, boolean findUnexplored) {
        return unsupported();
    }

    public static void updateResources() {
        unsupported();
    }

    public static void updateRecipes() {
        unsupported();
    }

    public static boolean addRecipe(Recipe recipe, boolean resend) {
        return unsupported();
    }

    public static boolean removeRecipe(NamespacedKey key, boolean resend) {
        return unsupported();
    }

    public static int broadcast(Component message) {
        return unsupported();
    }

    public static int broadcast(Component message, String permission) {
        return unsupported();
    }

    public static OfflinePlayer getOfflinePlayerIfCached(String name) {
        return unsupported();
    }

    public static <B extends BanList<E>, E> B getBanList(BanListType<B> type) {
        return unsupported();
    }

    public static CommandSender createCommandSender(Consumer<? super Component> feedback) {
        return unsupported();
    }

    public static Inventory createInventory(InventoryHolder holder, InventoryType type, Component title) {
        return unsupported();
    }

    public static Inventory createInventory(InventoryHolder holder, int size, Component title)
            throws IllegalArgumentException {
        return unsupported();
    }

    public static Merchant createMerchant(Component title) {
        return unsupported();
    }

    public static Component motd() {
        return unsupported();
    }

    public static void motd(Component motd) {
        unsupported();
    }

    public static Component shutdownMessage() {
        return unsupported();
    }

    public static double[] getTPS() {
        return unsupported();
    }

    public static long[] getTickTimes() {
        return unsupported();
    }

    public static double getAverageTickTime() {
        return unsupported();
    }

    public static CommandMap getCommandMap() {
        return unsupported();
    }

    public static void reloadPermissions() {
        unsupported();
    }

    public static boolean reloadCommandAliases() {
        return unsupported();
    }

    public static boolean suggestPlayerNamesWhenNullTabCompletions() {
        return unsupported();
    }

    public static String getPermissionMessage() {
        return unsupported();
    }

    public static Component permissionMessage() {
        return unsupported();
    }

    public static PlayerProfile createProfile(UUID uuid) {
        return unsupported();
    }

    public static PlayerProfile createProfile(String name) {
        return unsupported();
    }

    public static PlayerProfile createProfile(UUID uuid, String name) {
        return unsupported();
    }

    public static PlayerProfile createProfileExact(UUID uuid, String name) {
        return unsupported();
    }

    public static int getCurrentTick() {
        return unsupported();
    }

    public static boolean isStopping() {
        return unsupported();
    }

    public static MobGoals getMobGoals() {
        return unsupported();
    }

    public static DatapackManager getDatapackManager() {
        return unsupported();
    }

    public static PotionBrewer getPotionBrewer() {
        return unsupported();
    }

    public static RegionScheduler getRegionScheduler() {
        return unsupported();
    }

    public static AsyncScheduler getAsyncScheduler() {
        return unsupported();
    }

    public static GlobalRegionScheduler getGlobalRegionScheduler() {
        return unsupported();
    }

    public static boolean isOwnedByCurrentRegion(World world, Position position) {
        return unsupported();
    }

    public static boolean isOwnedByCurrentRegion(World world, Position position, int squareRadius) {
        return unsupported();
    }

    public static boolean isOwnedByCurrentRegion(Location location) {
        return unsupported();
    }

    public static boolean isOwnedByCurrentRegion(Location location, int squareRadius) {
        return unsupported();
    }

    public static boolean isOwnedByCurrentRegion(Block block) {
        return unsupported();
    }

    public static boolean isOwnedByCurrentRegion(World world, int chunkX, int chunkZ) {
        return unsupported();
    }

    public static boolean isOwnedByCurrentRegion(World world, int blockX, int blockY, int blockZ) {
        return unsupported();
    }

    public static boolean isOwnedByCurrentRegion(Entity entity) {
        return unsupported();
    }

    private static <T> T unsupported() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
