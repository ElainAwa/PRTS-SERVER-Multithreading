/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.ItemStack.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.ItemStack.class, remap = false)
public abstract class PaperItemStackApiMixin {

    public io.papermc.paper.persistence.PersistentDataContainerView getPersistentDataContainer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack withType(org.bukkit.Material arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean editMeta(java.util.function.Consumer<? super org.bukkit.inventory.meta.ItemMeta> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <M extends org.bukkit.inventory.meta.ItemMeta> boolean editMeta(
            java.lang.Class<M> arg0, java.util.function.Consumer<? super M> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack enchantWithLevels(int arg0, boolean arg1, java.util.Random arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack enchantWithLevels(
            int arg0, io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.enchantments.Enchantment> arg1, java.util.Random arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.event.HoverEvent<net.kyori.adventure.text.event.HoverEvent.ShowItem> asHoverEvent(
            java.util.function.UnaryOperator<net.kyori.adventure.text.event.HoverEvent.ShowItem> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack ensureServerConversions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public byte[] serializeAsBytes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getI18NDisplayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMaxItemUseDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMaxItemUseDuration(org.bukkit.entity.LivingEntity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack asOne() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack asQuantity(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack add() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack add(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack subtract() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack subtract(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<java.lang.String> getLore() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<net.kyori.adventure.text.Component> lore() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLore(java.util.List<java.lang.String> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lore(java.util.List<? extends net.kyori.adventure.text.Component> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void addItemFlags(org.bukkit.inventory.ItemFlag... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void removeItemFlags(org.bukkit.inventory.ItemFlag... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<org.bukkit.inventory.ItemFlag> getItemFlags() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasItemFlag(org.bukkit.inventory.ItemFlag arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.inventory.ItemRarity getRarity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isRepairableBy(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean canRepair(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack damage(int arg0, org.bukkit.entity.LivingEntity arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isEmpty() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<net.kyori.adventure.text.Component> computeTooltipLines(
            io.papermc.paper.inventory.tooltip.TooltipContext arg0, org.bukkit.entity.Player arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
