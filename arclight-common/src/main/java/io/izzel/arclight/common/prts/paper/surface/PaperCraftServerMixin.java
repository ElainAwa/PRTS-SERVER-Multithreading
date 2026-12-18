/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.CraftServer.class, remap = false)
public abstract class PaperCraftServerMixin {

    public boolean addRecipe(org.bukkit.inventory.Recipe arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.command.CommandSender createCommandSender(java.util.function.Consumer arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack createExplorerMap(
            org.bukkit.World arg0,
            org.bukkit.Location arg1,
            org.bukkit.generator.structure.StructureType arg2,
            org.bukkit.map.MapCursor.Type arg3,
            int arg4,
            boolean arg5
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.Merchant createMerchant(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.profile.PlayerProfile createProfileExact(
            java.util.UUID arg0,
            java.lang.String arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.threadedregions.scheduler.AsyncScheduler getAsyncScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getAverageTickTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.BanList getBanList(io.papermc.paper.ban.BanListType arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.datapack.DatapackManager getDatapackManager() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler getGlobalRegionScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.entity.ai.MobGoals getMobGoals() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.OfflinePlayer getOfflinePlayerIfCached(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getPermissionMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.UUID getPlayerUniqueId(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.io.File getPluginsFolder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionBrewer getPotionBrewer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.threadedregions.scheduler.RegionScheduler getRegionScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long[] getTickTimes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.Location arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.World arg0, int arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.World arg0, int arg1, int arg2, int arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.World arg0, io.papermc.paper.math.Position arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.World arg0, io.papermc.paper.math.Position arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isTickingWorlds() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component permissionMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean reloadCommandAliases() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void reloadPermissions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean removeRecipe(org.bukkit.NamespacedKey arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean suggestPlayerNamesWhenNullTabCompletions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void updateRecipes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void updateResources() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
