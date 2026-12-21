/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperMagicNumbers;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.util.CraftMagicNumbers.class, remap = false)
public abstract class Paperutil_CraftMagicNumbersMixin {

    public net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
            colorDownsamplingGsonComponentSerializer() {
        return PaperMagicNumbers.colorDownsamplingGsonComponentSerializer();
    }

    public net.kyori.adventure.text.flattener.ComponentFlattener componentFlattener() {
        return PaperMagicNumbers.componentFlattener();
    }

    public java.util.List computeTooltipLines(
            org.bukkit.inventory.ItemStack arg0,
            io.papermc.paper.inventory.tooltip.TooltipContext arg1,
            org.bukkit.entity.Player arg2
    ) {
        return PaperMagicNumbers.computeTooltipLines(arg0, arg1, arg2);
    }

    public org.bukkit.inventory.ItemStack createEmptyStack() {
        // Paper ItemStack treats AIR as this empty Craft stack instead of constructing through ItemType.
        return org.bukkit.craftbukkit.v.inventory.CraftItemStack.asCraftMirror(
            net.minecraft.world.item.ItemStack.EMPTY);
    }

    public io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager createPluginLifecycleEventManager(
            org.bukkit.plugin.java.JavaPlugin arg0,
            java.util.function.BooleanSupplier arg1
    ) {
        // JavaPlugin constructs this manager in its constructor.
        // A throw here would stop every Bukkit plugin from loading.
        return new io.izzel.arclight.common.prts.papersupport.PaperPluginLifecycleManager(arg0, arg1);
    }

    public org.bukkit.entity.Entity deserializeEntity(byte[] arg0, org.bukkit.World arg1, boolean arg2) {
        return PaperMagicNumbers.deserializeEntity(arg0, arg1, arg2);
    }

    public org.bukkit.inventory.ItemStack deserializeItem(byte[] arg0) {
        return PaperMagicNumbers.deserializeItem(arg0);
    }

    public org.bukkit.inventory.ItemStack deserializeItemFromJson(com.google.gson.JsonObject arg0) {
        return PaperMagicNumbers.deserializeItemFromJson(arg0);
    }

    public org.bukkit.NamespacedKey getBiomeKey(org.bukkit.RegionAccessor arg0, int arg1, int arg2, int arg3) {
        return PaperMagicNumbers.getBiomeKey(arg0, arg1, arg2, arg3);
    }

    public org.bukkit.attribute.Attributable getDefaultEntityAttributes(org.bukkit.NamespacedKey arg0) {
        return PaperMagicNumbers.getDefaultEntityAttributes(arg0);
    }

    public java.lang.String getMainLevelName() {
        return PaperMagicNumbers.getMainLevelName();
    }

    public int getProtocolVersion() {
        return PaperMagicNumbers.getProtocolVersion();
    }

    public org.bukkit.Color getSpawnEggLayerColor(org.bukkit.entity.EntityType arg0, int arg1) {
        return PaperMagicNumbers.getSpawnEggLayerColor(arg0, arg1);
    }

    public java.lang.String getStatisticCriteriaKey(org.bukkit.Statistic arg0) {
        return PaperMagicNumbers.getStatisticCriteriaKey(arg0);
    }

    public io.papermc.paper.registry.tag.Tag getTag(io.papermc.paper.registry.tag.TagKey arg0) {
        return PaperMagicNumbers.getTag(arg0);
    }

    public java.lang.String getTimingsServerName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.util.VersionFetcher getVersionFetcher() {
        return PaperMagicNumbers.getVersionFetcher();
    }

    public net.kyori.adventure.text.serializer.gson.GsonComponentSerializer gsonComponentSerializer() {
        return PaperMagicNumbers.gsonComponentSerializer();
    }

    public boolean hasDefaultEntityAttributes(org.bukkit.NamespacedKey arg0) {
        return PaperMagicNumbers.hasDefaultEntityAttributes(arg0);
    }

    public boolean isSupportedApiVersion(java.lang.String arg0) {
        return PaperMagicNumbers.isSupportedApiVersion(arg0);
    }

    public boolean isValidRepairItemStack(org.bukkit.inventory.ItemStack arg0, org.bukkit.inventory.ItemStack arg1) {
        return PaperMagicNumbers.isValidRepairItemStack(arg0, arg1);
    }

    public net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer legacyComponentSerializer() {
        return PaperMagicNumbers.legacyComponentSerializer();
    }

    public int nextEntityId() {
        return PaperMagicNumbers.nextEntityId();
    }

    public net.kyori.adventure.text.serializer.plain.PlainComponentSerializer plainComponentSerializer() {
        return PaperMagicNumbers.plainComponentSerializer();
    }

    public net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer plainTextSerializer() {
        return PaperMagicNumbers.plainTextSerializer();
    }

    public void reportTimings() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component resolveWithContext(
            net.kyori.adventure.text.Component arg0,
            org.bukkit.command.CommandSender arg1,
            org.bukkit.entity.Entity arg2,
            boolean arg3
    ) throws java.io.IOException {
        return PaperMagicNumbers.resolveWithContext(arg0, arg1, arg2, arg3);
    }

    public byte[] serializeEntity(org.bukkit.entity.Entity arg0) {
        return PaperMagicNumbers.serializeEntity(arg0);
    }

    public byte[] serializeItem(org.bukkit.inventory.ItemStack arg0) {
        return PaperMagicNumbers.serializeItem(arg0);
    }

    public com.google.gson.JsonObject serializeItemAsJson(org.bukkit.inventory.ItemStack arg0) {
        return PaperMagicNumbers.serializeItemAsJson(arg0);
    }

    public void setBiomeKey(
            org.bukkit.RegionAccessor arg0,
            int arg1,
            int arg2,
            int arg3,
            org.bukkit.NamespacedKey arg4
    ) {
        PaperMagicNumbers.setBiomeKey(arg0, arg1, arg2, arg3, arg4);
    }
}
