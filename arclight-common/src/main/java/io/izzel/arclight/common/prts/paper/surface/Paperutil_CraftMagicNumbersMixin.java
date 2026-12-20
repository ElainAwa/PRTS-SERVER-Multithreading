/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.util.CraftMagicNumbers.class, remap = false)
public abstract class Paperutil_CraftMagicNumbersMixin {

    public net.kyori.adventure.text.serializer.gson.GsonComponentSerializer colorDownsamplingGsonComponentSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.flattener.ComponentFlattener componentFlattener() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List computeTooltipLines(
            org.bukkit.inventory.ItemStack arg0,
            io.papermc.paper.inventory.tooltip.TooltipContext arg1,
            org.bukkit.entity.Player arg2
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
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
        return new io.izzel.arclight.common.prts.support.PaperPluginLifecycleManager(arg0, arg1);
    }

    public org.bukkit.entity.Entity deserializeEntity(byte[] arg0, org.bukkit.World arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack deserializeItem(byte[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack deserializeItemFromJson(com.google.gson.JsonObject arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.NamespacedKey getBiomeKey(org.bukkit.RegionAccessor arg0, int arg1, int arg2, int arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.attribute.Attributable getDefaultEntityAttributes(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getMainLevelName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getProtocolVersion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Color getSpawnEggLayerColor(org.bukkit.entity.EntityType arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getStatisticCriteriaKey(org.bukkit.Statistic arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.registry.tag.Tag getTag(io.papermc.paper.registry.tag.TagKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getTimingsServerName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.serializer.gson.GsonComponentSerializer gsonComponentSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasDefaultEntityAttributes(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isSupportedApiVersion(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isValidRepairItemStack(org.bukkit.inventory.ItemStack arg0, org.bukkit.inventory.ItemStack arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer legacyComponentSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int nextEntityId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.serializer.plain.PlainComponentSerializer plainComponentSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer plainTextSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void reportTimings() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component resolveWithContext(
            net.kyori.adventure.text.Component arg0,
            org.bukkit.command.CommandSender arg1,
            org.bukkit.entity.Entity arg2,
            boolean arg3
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public byte[] serializeEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public byte[] serializeItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.google.gson.JsonObject serializeItemAsJson(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setBiomeKey(
            org.bukkit.RegionAccessor arg0,
            int arg1,
            int arg2,
            int arg3,
            org.bukkit.NamespacedKey arg4
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
