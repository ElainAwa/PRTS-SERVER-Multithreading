/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperServers;
import org.bukkit.craftbukkit.v.CraftServer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftServer.class, remap = false)
public abstract class PaperCraftServerMixin {

    private CraftServer self() {
        return (CraftServer) (Object) this;
    }

    public boolean addRecipe(org.bukkit.inventory.Recipe arg0, boolean arg1) {
        return PaperServers.addRecipe(this.self(), arg0, arg1);
    }

    public org.bukkit.command.CommandSender createCommandSender(java.util.function.Consumer arg0) {
        return PaperServers.createCommandSender(arg0);
    }

    public org.bukkit.inventory.ItemStack createExplorerMap(
            org.bukkit.World arg0,
            org.bukkit.Location arg1,
            org.bukkit.generator.structure.StructureType arg2,
            org.bukkit.map.MapCursor.Type arg3,
            int arg4,
            boolean arg5
    ) {
        return PaperServers.createExplorerMap(arg0, arg1, arg2, arg3, arg4, arg5);
    }

    public org.bukkit.inventory.Merchant createMerchant(net.kyori.adventure.text.Component arg0) {
        return PaperServers.createMerchant(this.self(), arg0);
    }

    public com.destroystokyo.paper.profile.PlayerProfile createProfileExact(
            java.util.UUID arg0,
            java.lang.String arg1
    ) {
        return PaperServers.createProfileExact(arg0, arg1);
    }

    public io.papermc.paper.threadedregions.scheduler.AsyncScheduler getAsyncScheduler() {
        return PaperServers.asyncScheduler();
    }

    public double getAverageTickTime() {
        return PaperServers.averageTickTime(this.self());
    }

    public org.bukkit.BanList getBanList(io.papermc.paper.ban.BanListType arg0) {
        return PaperServers.getBanList(this.self(), arg0);
    }

    public io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler getGlobalRegionScheduler() {
        return PaperServers.globalScheduler();
    }

    public com.destroystokyo.paper.entity.ai.MobGoals getMobGoals() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.OfflinePlayer getOfflinePlayerIfCached(java.lang.String arg0) {
        return PaperServers.getOfflinePlayerIfCached(this.self(), arg0);
    }

    public java.lang.String getPermissionMessage() {
        return PaperServers.permissionMessage();
    }

    public java.util.UUID getPlayerUniqueId(java.lang.String arg0) {
        return PaperServers.getPlayerUniqueId(this.self(), arg0);
    }

    public java.io.File getPluginsFolder() {
        return PaperServers.pluginsFolder(this.self());
    }

    public org.bukkit.potion.PotionBrewer getPotionBrewer() {
        return PaperServers.potionBrewer();
    }

    public io.papermc.paper.threadedregions.scheduler.RegionScheduler getRegionScheduler() {
        return PaperServers.regionScheduler();
    }

    public long[] getTickTimes() {
        return PaperServers.tickTimes(this.self());
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.Location arg0) {
        return PaperServers.isOwnedByCurrentRegion(arg0);
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.Location arg0, int arg1) {
        return PaperServers.isOwnedByCurrentRegion(arg0);
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.World arg0, int arg1, int arg2) {
        return PaperServers.isOwnedByCurrentRegion();
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.World arg0, int arg1, int arg2, int arg3) {
        return PaperServers.isOwnedByCurrentRegion();
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.World arg0, io.papermc.paper.math.Position arg1) {
        return PaperServers.isOwnedByCurrentRegion(arg0, arg1);
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.World arg0, io.papermc.paper.math.Position arg1, int arg2) {
        return PaperServers.isOwnedByCurrentRegion(arg0, arg1);
    }

    public boolean isOwnedByCurrentRegion(org.bukkit.entity.Entity arg0) {
        return PaperServers.isOwnedByCurrentRegion(arg0);
    }

    public boolean isTickingWorlds() {
        return PaperServers.isTickingWorlds(this.self());
    }

    public net.kyori.adventure.text.Component permissionMessage() {
        return PaperServers.permissionMessageComponent();
    }

    public boolean reloadCommandAliases() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void reloadPermissions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean removeRecipe(org.bukkit.NamespacedKey arg0, boolean arg1) {
        return PaperServers.removeRecipe(this.self(), arg0, arg1);
    }

    public boolean suggestPlayerNamesWhenNullTabCompletions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void updateRecipes() {
        PaperServers.updateRecipes(this.self());
    }

    public void updateResources() {
        PaperServers.updateResources(this.self());
    }
}
