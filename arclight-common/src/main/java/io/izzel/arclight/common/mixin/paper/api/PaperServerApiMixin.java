/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Server.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Server.class, remap = false)
public interface PaperServerApiMixin {

    public default java.io.File getPluginsFolder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getMinecraftVersion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void broadcast(net.md_5.bungee.api.chat.BaseComponent arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void broadcast(net.md_5.bungee.api.chat.BaseComponent... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.UUID getPlayerUniqueId(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isTickingWorlds() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.World getWorld(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.World getWorld(net.kyori.adventure.key.Key arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack createExplorerMap(
            org.bukkit.World arg0, org.bukkit.Location arg1, org.bukkit.generator.structure.StructureType arg2, org.bukkit.map.MapCursor.Type arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack createExplorerMap(
            org.bukkit.World arg0, org.bukkit.Location arg1, org.bukkit.generator.structure.StructureType arg2, org.bukkit.map.MapCursor.Type arg3, int arg4, boolean arg5) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void updateResources() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void updateRecipes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean addRecipe(org.bukkit.inventory.Recipe arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean removeRecipe(org.bukkit.NamespacedKey arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int broadcast(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int broadcast(net.kyori.adventure.text.Component arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.OfflinePlayer getOfflinePlayerIfCached(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <B extends org.bukkit.BanList<E>, E> B getBanList(io.papermc.paper.ban.BanListType<B> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.command.CommandSender createCommandSender(
            java.util.function.Consumer<? super net.kyori.adventure.text.Component> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder arg0, org.bukkit.event.inventory.InventoryType arg1, net.kyori.adventure.text.Component arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder arg0, int arg1, net.kyori.adventure.text.Component arg2) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.Merchant createMerchant(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component motd() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void motd(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component shutdownMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default double[] getTPS() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default long[] getTickTimes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default double getAverageTickTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.command.CommandMap getCommandMap() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void reloadPermissions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean reloadCommandAliases() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean suggestPlayerNamesWhenNullTabCompletions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getPermissionMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component permissionMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.profile.PlayerProfile createProfile(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.profile.PlayerProfile createProfile(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.profile.PlayerProfile createProfile(
            java.util.UUID arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.profile.PlayerProfile createProfileExact(
            java.util.UUID arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getCurrentTick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isStopping() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.entity.ai.MobGoals getMobGoals() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.datapack.DatapackManager getDatapackManager() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.potion.PotionBrewer getPotionBrewer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.threadedregions.scheduler.RegionScheduler getRegionScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.threadedregions.scheduler.AsyncScheduler getAsyncScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler getGlobalRegionScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isOwnedByCurrentRegion(org.bukkit.World arg0, io.papermc.paper.math.Position arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isOwnedByCurrentRegion(
            org.bukkit.World arg0, io.papermc.paper.math.Position arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isOwnedByCurrentRegion(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isOwnedByCurrentRegion(org.bukkit.Location arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isOwnedByCurrentRegion(org.bukkit.block.Block arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isOwnedByCurrentRegion(org.bukkit.World arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isOwnedByCurrentRegion(org.bukkit.World arg0, int arg1, int arg2, int arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isOwnedByCurrentRegion(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
