/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import io.izzel.arclight.common.paper.PaperBukkitStatics;
import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Server. Each one reads data the server already stores.
@Mixin(value = org.bukkit.Server.class, remap = false)
public interface PaperServerApiMixin {

    public default java.lang.String getMinecraftVersion() {
        return PaperBukkitStatics.getMinecraftVersion();
    }

    public default org.bukkit.World getWorld(org.bukkit.NamespacedKey arg0) {
        return PaperBukkitStatics.getWorld(arg0);
    }

    public default org.bukkit.World getWorld(net.kyori.adventure.key.Key arg0) {
        return PaperBukkitStatics.getWorld(arg0);
    }

    public default int broadcast(net.kyori.adventure.text.Component arg0) {
        return PaperBukkitStatics.broadcast(arg0);
    }

    public default int broadcast(net.kyori.adventure.text.Component arg0, java.lang.String arg1) {
        return PaperBukkitStatics.broadcast(arg0, arg1);
    }

    public default org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder arg0, org.bukkit.event.inventory.InventoryType arg1, net.kyori.adventure.text.Component arg2) {
        return PaperBukkitStatics.createInventory(arg0, arg1, arg2);
    }

    public default org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder arg0, int arg1, net.kyori.adventure.text.Component arg2) throws java.lang.IllegalArgumentException {
        return PaperBukkitStatics.createInventory(arg0, arg1, arg2);
    }

    public default net.kyori.adventure.text.Component motd() {
        return PaperBukkitStatics.motd();
    }

    public default net.kyori.adventure.text.Component shutdownMessage() {
        return PaperBukkitStatics.shutdownMessage();
    }

    public default double[] getTPS() {
        return PaperBukkitStatics.getTPS();
    }

    public default org.bukkit.command.CommandMap getCommandMap() {
        return PaperBukkitStatics.getCommandMap();
    }

    public default com.destroystokyo.paper.profile.PlayerProfile createProfile(java.util.UUID arg0) {
        return PaperBukkitStatics.createProfile(arg0);
    }

    public default com.destroystokyo.paper.profile.PlayerProfile createProfile(java.lang.String arg0) {
        return PaperBukkitStatics.createProfile(arg0);
    }

    public default com.destroystokyo.paper.profile.PlayerProfile createProfile(
            java.util.UUID arg0, java.lang.String arg1) {
        return PaperBukkitStatics.createProfile(arg0, arg1);
    }

    public default int getCurrentTick() {
        return PaperBukkitStatics.getCurrentTick();
    }

    public default boolean isStopping() {
        return PaperBukkitStatics.isStopping();
    }
}
