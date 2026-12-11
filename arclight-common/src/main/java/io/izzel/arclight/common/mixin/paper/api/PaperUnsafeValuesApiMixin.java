/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.UnsafeValues.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.UnsafeValues.class, remap = false)
public interface PaperUnsafeValuesApiMixin {

    public default net.kyori.adventure.text.flattener.ComponentFlattener componentFlattener() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.serializer.plain.PlainComponentSerializer plainComponentSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer plainTextSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.serializer.gson.GsonComponentSerializer gsonComponentSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.serializer.gson.GsonComponentSerializer colorDownsamplingGsonComponentSerializer(
            ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer legacyComponentSerializer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component resolveWithContext(
            net.kyori.adventure.text.Component arg0, org.bukkit.command.CommandSender arg1, org.bukkit.entity.Entity arg2, boolean arg3) throws java.io.IOException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void reportTimings() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isSupportedApiVersion(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getTimingsServerName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.util.VersionFetcher getVersionFetcher() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default byte[] serializeItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack deserializeItem(byte[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.google.gson.JsonObject serializeItemAsJson(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack deserializeItemFromJson(
            com.google.gson.JsonObject arg0) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default byte[] serializeEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity deserializeEntity(byte[] arg0, org.bukkit.World arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity deserializeEntity(byte[] arg0, org.bukkit.World arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int nextEntityId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getMainLevelName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getProtocolVersion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isValidRepairItemStack(
            org.bukkit.inventory.ItemStack arg0, org.bukkit.inventory.ItemStack arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasDefaultEntityAttributes(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.attribute.Attributable getDefaultEntityAttributes(org.bukkit.NamespacedKey arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.NamespacedKey getBiomeKey(org.bukkit.RegionAccessor arg0, int arg1, int arg2, int arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setBiomeKey(
            org.bukkit.RegionAccessor arg0, int arg1, int arg2, int arg3, org.bukkit.NamespacedKey arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getStatisticCriteriaKey(org.bukkit.Statistic arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Color getSpawnEggLayerColor(org.bukkit.entity.EntityType arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager<org.bukkit.plugin.Plugin> createPluginLifecycleEventManager(
            org.bukkit.plugin.java.JavaPlugin arg0, java.util.function.BooleanSupplier arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.List<net.kyori.adventure.text.Component> computeTooltipLines(
            org.bukkit.inventory.ItemStack arg0, io.papermc.paper.inventory.tooltip.TooltipContext arg1, org.bukkit.entity.Player arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <A extends org.bukkit.Keyed, M> io.papermc.paper.registry.tag.Tag<A> getTag(
            io.papermc.paper.registry.tag.TagKey<A> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack createEmptyStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
